package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.gov.hmcts.opal.support.RespondentAccountCaseInformationDatabaseFixture;
import uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementRequests;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import javax.sql.DataSource;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;

/** Coordinates independent requests at real audit boundaries and verifies the PostgreSQL lock wait. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true", "launchdarkly.sdk-key=test-case-concurrency",
    "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RespondentAccountCaseInformationConcurrencyIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoSpyBean
    private RespondentAccountAuditRepository audit;
    @MockitoSpyBean
    private RespondentAccountWriteRepository accounts;
    @MockitoSpyBean
    private RespondentAccountCaseInformationRepository information;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;

    @BeforeEach
    void prepare() {
        new RespondentAccountCaseInformationDatabaseFixture(dataSource, jdbc, transactions).reset();
        when(launchDarkly.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), eq(false)))
            .thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void selectionOnlyAndSelectionWithReferencesUseConsistentWriteOrder() throws Exception {
        overlap(false, false,
            "{\"authority\":{\"central_authority_id\":\"931202\",\"remo_reference\":\"FR/2026/00482\","
                + "\"ca_reference\":\"CA/2026/01842\"}}",
            "{\"authority\":{\"central_authority_id\":\"931202\",\"remo_reference\":\"FR/2026/00991\","
                + "\"ca_reference\":\"CA/2026/00315\"}}");
        assertThat(jdbc.queryForObject("SELECT remo_reference FROM respondent_accounts"
            + " WHERE respondent_account_id=930001",
            String.class)).isEqualTo("FR/2026/00482");
        assertThat(jdbc.queryForList("SELECT field_code::integer FROM amendments", Integer.class)).containsExactly(58);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void concurrentAbsentSelectionsRollBackTheLosingInsertedAssociation() throws Exception {
        jdbc.update("DELETE FROM respondent_account_parties WHERE respondent_account_party_id=931101");
        overlap(false, false,
            "{\"authority\":{\"central_authority_id\":\"931201\",\"remo_reference\":\"FR/2026/00661\","
                + "\"ca_reference\":\"CA/2026/00031\"}}",
            "{\"authority\":{\"central_authority_id\":\"931202\",\"remo_reference\":\"FR/2026/00991\","
                + "\"ca_reference\":\"CA/2026/00315\"}}");
        verify(information).findVersionNumber(930001L);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM respondent_account_parties "
            + " WHERE respondent_account_id=930001 AND association_type='Central Authority'", Integer.class))
            .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT associated_account_id FROM respondent_account_parties "
            + " WHERE respondent_account_id=930001 AND association_type='Central Authority'", Long.class))
            .isEqualTo(931201L);
        assertThat(jdbc.queryForMap("SELECT remo_reference, ca_reference FROM respondent_accounts "
            + " WHERE respondent_account_id=930001"))
            .containsEntry("remo_reference", "FR/2026/00661")
            .containsEntry("ca_reference", "CA/2026/00031");
        assertThat(jdbc.queryForList("SELECT field_code::integer FROM amendments", Integer.class))
            .containsExactlyInAnyOrder(56, 57, 58);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void patchWinnerMakesTheWaitingFullPutStale() throws Exception {
        overlap(false, true, "{\"account_comment\":\"Please use the updated case reference.\"}", changedParty());
        assertThat(jdbc.queryForObject("SELECT surname FROM parties WHERE party_id=930011", String.class))
            .isEqualTo("Turner");
        assertThat(jdbc.queryForList("SELECT field_code::integer FROM amendments", Integer.class)).containsExactly(55);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void fullPutWinnerRollsBackTheWaitingPatch() throws Exception {
        overlap(true, false, changedParty(), "{\"account_comment\":\"Please use the updated case reference.\"}");
        assertThat(jdbc.queryForObject("SELECT account_comment FROM respondent_accounts"
            + " WHERE respondent_account_id=930001",
            String.class)).isEqualTo("Please quote the case reference.");
        assertThat(jdbc.queryForObject("SELECT surname FROM parties WHERE party_id=930011", String.class))
            .isEqualTo("Wilson");
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void committedChangeBetweenSnapshotAndWritableLoadCannotBeOverwritten() throws Exception {
        var firstSnapshot = new AtomicBoolean(true);
        var repositoryDelegate = mockingDetails(information).getMockCreationSettings().getDefaultAnswer();
        doAnswer(call -> {
            jdbc.execute("SET LOCAL lock_timeout='5s'");
            var snapshot = repositoryDelegate.answer(call);
            if (firstSnapshot.getAndSet(false)) {
                // Commit a real competing request after the losing request has read its original snapshot.
                var executor = Executors.newVirtualThreadPerTaskExecutor();
                var winner = executor.submit((Callable<Integer>) () -> mvc.perform(request(false)
                    .content("{\"account_comment\":\"Please send correspondence by post.\"}"))
                    .andReturn().getResponse().getStatus());
                try {
                    assertThat(winner.get(10, TimeUnit.SECONDS)).isEqualTo(200);
                } finally {
                    winner.cancel(true);
                    executor.shutdownNow();
                    assertThat(executor.awaitTermination(5, TimeUnit.SECONDS))
                        .as("competing request terminated").isTrue();
                }
            }
            return snapshot;
        }).when(information).findAccountComment(930001L);

        assertThat(mvc.perform(request(false).content("{\"account_comment\":\"Please quote the updated reference.\"}"))
            .andReturn().getResponse().getStatus()).isEqualTo(409);
        assertThat(jdbc.queryForObject("SELECT account_comment FROM respondent_accounts"
            + " WHERE respondent_account_id=930001", String.class)).isEqualTo("Please send correspondence by post.");
        assertThat(jdbc.queryForObject("SELECT version_number FROM respondent_accounts"
            + " WHERE respondent_account_id=930001", Long.class)).isEqualTo(8L);
        assertThat(jdbc.queryForList("SELECT field_code::integer FROM amendments", Integer.class)).containsExactly(55);
        assertThat(jdbc.queryForObject("SELECT new_value FROM amendments", String.class))
            .isEqualTo("Please send correspondence by post.");
        verify(logging, times(1)).personalDataAccessLogAsync(any());
    }

    private void overlap(boolean firstPut, boolean secondPut, String firstBody, String secondBody) throws Exception {
        var isFirst = ThreadLocal.withInitial(() -> false);
        var firstFlushed = new CountDownLatch(1);
        var releaseCommit = new CountDownLatch(1);
        var secondPid = new AtomicInteger();
        var secondRolledBack = new AtomicBoolean();
        // Spring Data's spy delegates to a repository proxy; an interface method has no callRealMethod body.
        var repositoryDelegate = mockingDetails(accounts).getMockCreationSettings().getDefaultAnswer();
        var informationDelegate = mockingDetails(information).getMockCreationSettings().getDefaultAnswer();
        doAnswer(call -> {
            jdbc.execute("SET LOCAL lock_timeout='10s'");
            if (!isFirst.get()) {
                secondPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void afterCompletion(int status) {
                        secondRolledBack.set(status == STATUS_ROLLED_BACK);
                    }
                });
            }
            return call.callRealMethod();
        }).when(audit).initialise(anyLong());
        doAnswer(call -> {
            jdbc.execute("SET LOCAL lock_timeout='10s'");
            if (!isFirst.get()) {
                secondPid.set(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            }
            return repositoryDelegate.answer(call);
        }).when(accounts).findLockedById(anyLong());
        doAnswer(call -> {
            var result = call.callRealMethod();
            if (isFirst.get()) {
                firstFlushed.countDown();
                await(releaseCommit);
            }
            return result;
        }).when(audit).finalise(eq(930001L), eq((short) 31003), any(String.class));
        doAnswer(call -> {
            assertThat(secondRolledBack.get()).as("failed amendment rolled back before version lookup").isTrue();
            return informationDelegate.answer(call);
        }).when(information).findVersionNumber(anyLong());

        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit((Callable<Integer>) () -> {
                isFirst.set(true);
                try {
                    return mvc.perform(request(firstPut).content(firstBody)).andReturn().getResponse().getStatus();
                } finally {
                    isFirst.remove();
                }
            });
            try {
                if (!firstFlushed.await(10, TimeUnit.SECONDS)) {
                    assertThat(first.get(1, TimeUnit.SECONDS)).as("first writer reached finalise").isEqualTo(200);
                    throw new AssertionError("First writer finished without reaching audit finalisation");
                }
                final var second = executor.submit(() ->
                    mvc.perform(request(secondPut).content(secondBody)).andReturn());
                awaitDatabaseWait(secondPid);
                releaseCommit.countDown();
                assertThat(first.get(15, TimeUnit.SECONDS)).isEqualTo(200);
                var result = second.get(15, TimeUnit.SECONDS);
                assertThat(result.getResponse().getStatus()).isEqualTo(409);
            } finally {
                releaseCommit.countDown();
            }
        }
        assertThat(jdbc.queryForObject("SELECT version_number FROM respondent_accounts"
            + " WHERE respondent_account_id=930001",
            Long.class)).isEqualTo(8L);
        verify(logging, times(1)).personalDataAccessLogAsync(any());
    }

    private void awaitDatabaseWait(AtomicInteger pid) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        while (System.nanoTime() < deadline) {
            if (pid.get() != 0 && Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT cardinality(pg_blocking_pids(?))>0", Boolean.class, pid.get()))) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Competing request did not reach a real PostgreSQL lock wait");
    }

    private static MockHttpServletRequestBuilder request(boolean replace) {
        return (replace ? put("/respondent-accounts/930001/respondent-account-party")
            : patch("/respondent-accounts/930001")).with(authentication(
                DraftCasefileHttpFixture.token((short) 31003, ACCOUNT_MAINTENANCE)))
            .contentType("application/json").accept("application/json").header("If-Match", "\"7\"");
    }

    private static String changedParty() {
        var body = RespondentAccountPartyReplacementRequests.json();
        ((ObjectNode) body.at("/respondent_account_party/individual_details")).put("surname", "Wilson");
        return body.toString();
    }

    private static void await(CountDownLatch latch) throws InterruptedException {
        assertThat(latch.await(10, TimeUnit.SECONDS)).as("bounded request coordination").isTrue();
    }
}
