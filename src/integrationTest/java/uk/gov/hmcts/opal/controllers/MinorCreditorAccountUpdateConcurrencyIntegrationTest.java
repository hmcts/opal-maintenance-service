package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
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
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.exception.CreditorAccountAuditException;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.CreditorAccountAuditRepository;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateDatabaseFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.util.concurrent.Callable;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateRequests.forAccount;

/** Coordinates actual independent PostgreSQL transactions; no production concurrency hooks. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true", "launchdarkly.sdk-key=test-minor-concurrency",
    "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MinorCreditorAccountUpdateConcurrencyIntegrationTest extends BaseIntegrationTest {
    private static final JsonMapper JSON = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoSpyBean
    private CreditorAccountAuditRepository audit;
    @MockitoSpyBean
    private MinorCreditorAccountDetailsRepository details;
    @Autowired
    private CreditorAccountRepository accounts;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    private MinorCreditorAccountUpdateDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new MinorCreditorAccountUpdateDatabaseFixture(jdbc, transactions);
        fixture.reset();
        when(launchDarkly.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), eq(false)))
            .thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void sameVersionWritersCommitExactlyOneWholeAmendment(boolean applicantConsumer) throws Exception {
        long id = applicantConsumer ? 957004 : 957001;
        var bothCaptured = new CountDownLatch(2);
        var sessions = ConcurrentHashMap.<Integer>newKeySet();
        doAnswer(call -> {
            jdbc.execute("SET LOCAL statement_timeout='15s'");
            call.callRealMethod();
            sessions.add(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            bothCaptured.countDown();
            assertThat(bothCaptured.await(10, TimeUnit.SECONDS)).as("both before-images captured").isTrue();
            return null;
        }).when(audit).initialise(id);

        var executor = Executors.newFixedThreadPool(2);
        try {
            var first = executor.submit((Callable<Integer>) () -> patchAddress(id, "Apartment 4"));
            // This consumer simulates the Applicant writer's shared-root contract, not an Applicant HTTP API.
            var second = executor.submit((Callable<Integer>) () -> applicantConsumer
                ? applicantConsumerWrite(id) : patchAddress(id, "Apartment 8"));
            assertThat(new int[] {first.get(25, TimeUnit.SECONDS), second.get(25, TimeUnit.SECONDS)})
                .containsExactlyInAnyOrder(200, 409);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(sessions).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT version_number FROM creditor_accounts WHERE creditor_account_id=?",
            Long.class, id)).isEqualTo(8);
        String saved = jdbc.queryForObject("SELECT address_line_2 FROM parties WHERE party_id=?",
            String.class, id + 100);
        assertThat(saved).isIn("Apartment 4", "Apartment 8");
        assertThat(jdbc.queryForList("SELECT new_value FROM amendments WHERE associated_record_id=?",
            String.class, Long.toString(id))).containsExactly(saved);
        verify(logging, times(applicantConsumer && saved.equals("Apartment 8") ? 0 : 1))
            .personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void auditFailureAfterCompetingCommitIsClassifiedAfterRollbackAsConflict() throws Exception {
        doAnswer(call -> {
            call.callRealMethod();
            var executor = Executors.newSingleThreadExecutor();
            try {
                executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status ->
                    jdbc.update("UPDATE creditor_accounts SET version_number=8 WHERE creditor_account_id=957001")))
                    .get(10, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
                assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            }
            throw new CreditorAccountAuditException("Synthetic failed snapshot");
        }).when(audit).initialise(anyLong());
        assertThat(patchAddress(957001, "Apartment 4")).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT address_line_2 FROM parties WHERE party_id=957101", String.class))
            .isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM amendments WHERE associated_record_id='957001'",
            Long.class)).isZero();
        verify(logging, times(0)).personalDataAccessLogAsync(any());
    }

    private int applicantConsumerWrite(long id) {
        try {
            new TransactionTemplate(transactions).executeWithoutResult(status -> {
                assertThat(accounts.findMinorCreditorById(id).orElseThrow().getVersionNumber()).isEqualTo(7);
                audit.initialise(id);
                jdbc.update("UPDATE parties SET address_line_2='Apartment 8' WHERE party_id=?", id + 100);
                audit.finalise(id, (short) 31971, "applicant-consumer");
                accounts.advanceVersionIfCurrent(id, 7);
            });
            return 200;
        } catch (ObjectOptimisticLockingFailureException conflict) {
            return 409;
        }
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void concurrentSaveCannotTurnUnchangedRequestIntoUnvalidatedSuccess() throws Exception {
        var delegate = mockingDetails(details).getMockCreationSettings().getDefaultAnswer();
        doAnswer(call -> {
            var executor = Executors.newSingleThreadExecutor();
            try {
                executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    jdbc.update("UPDATE parties SET address_line_2='Apartment 8' WHERE party_id=957101");
                    jdbc.update("UPDATE creditor_accounts SET version_number=8 WHERE creditor_account_id=957001");
                })).get(10, TimeUnit.SECONDS);
            } finally {
                executor.shutdownNow();
                assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();
            }
            return delegate.answer(call);
        }).when(details).findDetails(957001L);
        var request = forAccount(957001);
        assertThat(mvc.perform(patch("/minor-creditor-accounts/957001")
            .with(authentication(DraftCasefileHttpFixture.token((short) 31971, ACCOUNT_MAINTENANCE)))
            .header("If-Match", "\"7\"").contentType("application/json").content(JSON.writeValueAsBytes(request)))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        verify(logging, times(0)).personalDataAccessLogAsync(any());
    }

    private int patchAddress(long id, String address) throws Exception {
        var request = forAccount(id);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2(address);
        return mvc.perform(patch("/minor-creditor-accounts/{id}", id)
            .with(authentication(DraftCasefileHttpFixture.token((short) 31971, ACCOUNT_MAINTENANCE)))
            .header("If-Match", "\"7\"").contentType("application/json").content(JSON.writeValueAsBytes(request)))
            .andReturn().getResponse().getStatus();
    }
}
