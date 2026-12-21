package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.support.AccountNoteDatabaseFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static uk.gov.hmcts.opal.support.AccountNoteDatabaseFixture.OWNING_BU;
import static uk.gov.hmcts.opal.support.AccountNoteRequests.body;
import static uk.gov.hmcts.opal.support.AccountNoteRequests.token;

/** Real concurrent database sessions, coordinated at existing repository boundaries without production hooks. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false", "launchdarkly.enabled=true",
    "launchdarkly.sdk-key=test-note-concurrency"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccountNoteConcurrencyIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoSpyBean
    private RespondentAccountWriteRepository respondents;
    @MockitoSpyBean
    private CreditorAccountRepository creditors;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    private AccountNoteDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new AccountNoteDatabaseFixture(jdbc, transactions);
        fixture.prepare();
        when(launchDarkly.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), eq(false)))
            .thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @ParameterizedTest
    @CsvSource({"RESPONDENT_ACCOUNT,RESPONDENT_ACCOUNT,958001", "APPLICANT_ACCOUNT,APPLICANT_ACCOUNT,958101",
        "MINOR_CREDITOR_ACCOUNT,MINOR_CREDITOR_ACCOUNT,958102", "APPLICANT_ACCOUNT,MINOR_CREDITOR_ACCOUNT,958103"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void sameVersionRequestsCommitOneNoteAcrossLogicalRoutes(NoteAccountType firstType,
                                                            NoteAccountType secondType, long id) throws Exception {
        Set<Integer> sessions = ConcurrentHashMap.newKeySet();
        coordinateTargets(id, sessions);
        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit((Callable<Integer>) () ->
                add(firstType, id, "First deliberately submitted note."));
            var second = executor.submit((Callable<Integer>) () ->
                add(secondType, id, "Second deliberately submitted note."));
            assertThat(new int[] {first.get(25, TimeUnit.SECONDS), second.get(25, TimeUnit.SECONDS)})
                .containsExactlyInAnyOrder(201, 409);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(sessions).hasSize(2);
        assertThat(noteCount(id)).isEqualTo(1);
        String table = firstType == NoteAccountType.RESPONDENT_ACCOUNT ? "respondent_accounts" : "creditor_accounts";
        String key = firstType == NoteAccountType.RESPONDENT_ACCOUNT ? "respondent_account_id" : "creditor_account_id";
        assertThat(jdbc.queryForObject("SELECT version_number FROM " + table + " WHERE " + key + "=?", Long.class, id))
            .isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT note_text FROM notes WHERE note_type='NT' AND associated_record_id=?",
            String.class, Long.toString(id)))
            .isIn("First deliberately submitted note.", "Second deliberately submitted note.");
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void anExistingAccountWriterSharesTheSameOptimisticVersionContract() throws Exception {
        Set<Integer> sessions = ConcurrentHashMap.newKeySet();
        coordinateTargets(958001, sessions);
        var executor = Executors.newFixedThreadPool(2);
        int noteStatus;
        int writerStatus;
        try {
            var note = executor.submit((Callable<Integer>) () ->
                add(NoteAccountType.RESPONDENT_ACCOUNT, 958001, "A newly submitted account note."));
            var writer = executor.submit((Callable<Integer>) this::existingWriter);
            noteStatus = note.get(25, TimeUnit.SECONDS);
            writerStatus = writer.get(25, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(sessions).hasSize(2);
        assertThat((noteStatus == 201 && writerStatus == 409) || (noteStatus == 409 && writerStatus == 200)).isTrue();
        assertThat(jdbc.queryForObject("SELECT version_number FROM respondent_accounts "
            + "WHERE respondent_account_id=958001",
            Long.class)).isEqualTo(8);
        assertThat(noteCount(958001)).isEqualTo(noteStatus == 201 ? 1 : 0);
        assertThat(jdbc.queryForObject("SELECT account_comment FROM respondent_accounts "
            + "WHERE respondent_account_id=958001",
            String.class)).isEqualTo(writerStatus == 200 ? "Please use postal correspondence." : null);
        verify(logging, times(noteStatus == 201 ? 1 : 0)).personalDataAccessLogAsync(any());
    }

    private int existingWriter() {
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                assertThat(respondents.findNoteTargetById(958001L).orElseThrow().getVersionNumber()).isEqualTo(7);
                jdbc.update("UPDATE respondent_accounts SET account_comment='Please use postal correspondence.' "
                    + "WHERE respondent_account_id=958001");
                respondents.advanceVersionIfCurrent(958001L, 7);
            });
            return 200;
        } catch (ObjectOptimisticLockingFailureException conflict) {
            return 409;
        }
    }

    private void coordinateTargets(long id, Set<Integer> sessions) {
        var bothLoaded = new CountDownLatch(2);
        var respondentDelegate = mockingDetails(respondents).getMockCreationSettings().getDefaultAnswer();
        var creditorDelegate = mockingDetails(creditors).getMockCreationSettings().getDefaultAnswer();
        org.mockito.stubbing.Answer<Object> respondent = call -> {
            Object result = respondentDelegate.answer(call);
            awaitOtherTarget(bothLoaded, sessions);
            return result;
        };
        org.mockito.stubbing.Answer<Object> creditor = call -> {
            Object result = creditorDelegate.answer(call);
            awaitOtherTarget(bothLoaded, sessions);
            return result;
        };
        doAnswer(respondent).when(respondents).findNoteTargetById(id);
        doAnswer(creditor).when(creditors).findApplicantNoteTargetById(id);
        doAnswer(creditor).when(creditors).findMinorCreditorNoteTargetById(id);
    }

    private void awaitOtherTarget(CountDownLatch bothLoaded, Set<Integer> sessions) throws InterruptedException {
        jdbc.execute("SET LOCAL statement_timeout='15s'");
        sessions.add(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
        bothLoaded.countDown();
        assertThat(bothLoaded.await(10, TimeUnit.SECONDS)).as("both independent root versions loaded").isTrue();
    }

    private int add(NoteAccountType type, long id, String text) throws Exception {
        return mvc.perform(post("/notes").with(authentication(token(OWNING_BU, 32)))
            .header("Business-Unit-Id", OWNING_BU).header("If-Match", "\"7\"").contentType("application/json")
            .content(body(type, id, text))).andReturn().getResponse().getStatus();
    }

    private long noteCount(long id) {
        return jdbc.queryForObject("SELECT count(*) FROM notes WHERE note_type='NT' AND associated_record_id=?",
            Long.class, Long.toString(id));
    }
}
