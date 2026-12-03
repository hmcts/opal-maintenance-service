package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.entity.PartyEntity;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyResponse;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.mapper.RespondentAccountPartyReplacementMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementDatabaseFixture;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementRequests.request;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false", "management.health.redis.enabled=false", "launchdarkly.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccountDetailsTransactionIntegrationTest extends BaseIntegrationTest {
    private static final Instant NOW = Instant.parse("2026-11-30T12:00:00Z");

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private RespondentAccountPartyReplacementService service;
    @Autowired
    private RespondentAccountPartyLockService locks;
    @MockitoSpyBean
    private RespondentAccountAuditRepository audit;
    @MockitoSpyBean
    private RespondentAccountWriteRepository accounts;
    @MockitoSpyBean
    private RespondentAccountResponseValidator responses;
    @MockitoSpyBean
    private RespondentAccountPartyReplacementMapper replacementMapper;
    @MockitoBean
    private MaintenanceUserService users;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;

    @BeforeEach
    void prepare() {
        new RespondentAccountPartyReplacementDatabaseFixture(dataSource, jdbc, transactions).reset();
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(users.requireAuthorisedUser((short) 31003, ACCOUNT_MAINTENANCE))
            .thenReturn(new MaintenanceUser(123L, "test-bu-user", "Test user", "192.0.2.1"));
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @AfterEach
    void removeFailureFixtures() {
        jdbc.execute("DROP TRIGGER IF EXISTS p11786_commit_failure ON public.parties");
        jdbc.execute("DROP TRIGGER IF EXISTS p11786_flush_failure ON public.parties");
        jdbc.execute("DROP FUNCTION IF EXISTS public.p11786_commit_failure()");
        jdbc.execute("DROP FUNCTION IF EXISTS public.p11786_flush_failure()");
        jdbc.update("DELETE FROM respondent_account_parties WHERE respondent_account_party_id=930103");
        jdbc.update("DELETE FROM major_creditors WHERE major_creditor_id=930601");
    }

    @ParameterizedTest
    @ValueSource(strings = {"account", "party"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void lockingRequiresAnExistingTransaction(String target) {
        var account = accounts.findById(930001L).orElseThrow();
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();

        assertThatThrownBy(() -> {
            if ("account".equals(target)) {
                locks.lockAccount(930001L);
            } else {
                locks.lockPartyDetails(account, 930011L);
            }
        }).isInstanceOf(IllegalTransactionStateException.class);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void savesAllGroupsInOneTransactionAndKeepsUnrelatedAccountData() {
        jdbc.update("""
            UPDATE respondent_accounts SET account_comment='Correspondence held for review.',
                remo_reference='REMO-2026-014',ca_reference='CA-2026-014' WHERE respondent_account_id=930001
            """);
        jdbc.update("""
            INSERT INTO major_creditors
                (major_creditor_id,business_unit_id,major_creditor_code,name,address_line_1,active,central_authority)
            VALUES (930601,31003,'P786','West Midlands test Central Authority','20 Market Street',true,true)
            """);
        jdbc.update("""
            INSERT INTO respondent_account_parties
                (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
            VALUES (930103,930001,930601,'Central Authority')
            """);
        var finance = jdbc.queryForMap("SELECT * FROM respondent_accounts WHERE respondent_account_id=930001");
        finance.remove("version_number");
        final var associations = jdbc.queryForList("""
            SELECT * FROM respondent_account_parties WHERE respondent_account_id=930001
            ORDER BY respondent_account_party_id
            """);
        var beforeConnection = new AtomicReference<List<Object>>();
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            beforeConnection.set(connectionIdentity());
            assertThat(surname()).isEqualTo("Turner");
            verify(logging, never()).personalDataAccessLogAsync(any());
            return call.callRealMethod();
        }).when(audit).initialise(930001L);
        doAnswer(call -> {
            assertThat(connectionIdentity()).isEqualTo(beforeConnection.get());
            assertThat(surname()).isEqualTo("Wilson");
            assertThat(version()).isEqualTo(7);
            verify(logging, never()).personalDataAccessLogAsync(any());
            return call.callRealMethod();
        }).when(audit).finalise(930001L, (short) 31003, "test-bu-user");
        var request = request();
        var party = request.getRespondentAccountParty();
        party.getIndividualDetails().setSurname("Wilson");
        party.getIndividualDetails().getAliases().getFirst().setSurname("Harris");
        party.getEmploymentDetails().get().setEmployerName("Oakfield Motors Ltd");
        party.getThirdPartyDetails().get().setReference(org.openapitools.jackson.nullable.JsonNullable.of("HE/015"));
        var result = service.replaceParty(930001L, "\"7\"", request);
        assertThat(result.version()).isEqualTo(8);
        assertThat(result.response().getVersionNumber()).isEqualTo("8");
        assertThat(result.response().getDebtorDetailId()).isEqualTo("930301");
        assertThat(result.response().getThirdPartyContactId()).isEqualTo("930401");
        assertThat(result.response().getRespondentAccountParty().getIndividualDetails().getSurname())
            .isEqualTo("Wilson");
        assertThat(surname()).isEqualTo("Wilson");
        assertThat(version()).isEqualTo(8);
        assertThat(timestamp()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        var savedRoot = jdbc.queryForMap("SELECT * FROM respondent_accounts WHERE respondent_account_id=930001");
        savedRoot.remove("version_number");
        assertThat(savedRoot).isEqualTo(finance);
        assertThat(jdbc.queryForList("""
            SELECT * FROM respondent_account_parties WHERE respondent_account_id=930001
            ORDER BY respondent_account_party_id
            """)).isEqualTo(associations);
        assertThat(jdbc.queryForList("SELECT field_code FROM amendments ORDER BY field_code", Short.class))
            .containsExactly((short) 1, (short) 16, (short) 21, (short) 34);
        assertThat(jdbc.queryForMap("SELECT old_value,new_value FROM amendments WHERE field_code=1"))
            .containsEntry("old_value", "Mr Daniel James Turner").containsEntry("new_value", "Mr Daniel James Wilson");
        assertThat(jdbc.queryForMap("SELECT old_value,new_value FROM amendments WHERE field_code=16"))
            .containsEntry("old_value", "Daniel James Taylor").containsEntry("new_value", "Daniel James Harris");
        assertThat(jdbc.queryForList("SELECT amended_by,function_code FROM amendments"))
            .allSatisfy(row -> assertThat(row).containsEntry("amended_by", "test-bu-user")
                .containsEntry("function_code", "ACCOUNT_DETAILS"));
        verify(users).requireAuthorisedUser((short) 31003, ACCOUNT_MAINTENANCE);
        var logs = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(3)).personalDataAccessLogAsync(logs.capture());
        assertThat(logs.getAllValues()).allSatisfy(log ->
            assertThat(log.getCategory().name()).isEqualTo("ALTERATION"));
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void noOpHasNoWritesHistoryTimestampOrExternalPublication() {
        var before = snapshot();
        var result = service.replaceParty(930001L, "\"7\"", request());
        assertThat(result.version()).isEqualTo(7);
        assertThat(snapshot()).isEqualTo(before);
        verify(audit, never()).initialise(anyLong());
        verifyNoInteractions(logging);
        assertThatThrownBy(() -> service.replaceParty(930001L, "\"6\"", request()))
            .isInstanceOf(ResourceConflictException.class);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void reasonOnlyChangeSetsPartyTimestampAndPublishesWithoutABusinessAmendment() {
        jdbc.update("""
            UPDATE parties SET restrict_personal_information=true,restriction_reason='Contact through representative.'
            WHERE party_id=930011
            """);
        var request = request();
        request.getRespondentAccountParty().getIndividualDetails().restrictPersonalInformation(true)
            .restrictionReason("Contact through authorised solicitor.");
        service.replaceParty(930001L, "\"7\"", request);
        assertThat(timestamp()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(jdbc.queryForObject("SELECT restriction_reason FROM parties WHERE party_id=930011", String.class))
            .isEqualTo("Contact through authorised solicitor.");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM amendments", Integer.class)).isZero();
        assertThat(version()).isEqualTo(8);
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void optionalWhitespaceDoesNotCreateAnAmendmentWhenAnotherPartyFieldChanges() {
        jdbc.update("UPDATE parties SET address_line_4='   ' WHERE party_id=930011");
        var request = request();
        request.getRespondentAccountParty().getIndividualDetails().setSurname("Wilson");
        service.replaceParty(930001L, "\"7\"", request);
        assertThat(jdbc.queryForList("SELECT field_code FROM amendments ORDER BY field_code", Short.class))
            .containsExactly((short) 1);
        assertThat(jdbc.queryForObject("SELECT address_line_4 FROM parties WHERE party_id=930011", String.class))
            .isNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"alias", "employer", "other-information", "third-party"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void childOnlyChangesDoNotTouchThePartyTimestamp(String group) {
        final var timestamp = timestamp();
        var request = request();
        var party = request.getRespondentAccountParty();
        switch (group) {
            case "alias" -> party.getIndividualDetails().getAliases().getFirst().setSurname("Wilson");
            case "employer" -> party.getEmploymentDetails().get().setEmployerName("Oakfield Motors Ltd");
            case "other-information" ->
                party.getIndividualDetails().setOtherPersonalInformation("Requires large print.");
            case "third-party" -> party.getThirdPartyDetails().get().reference("HE/015");
            default -> throw new IllegalArgumentException("Unknown test group");
        }
        service.replaceParty(930001L, "\"7\"", request);
        assertThat(version()).isEqualTo(8);
        assertThat(timestamp()).isEqualTo(timestamp);
        if (group.equals("other-information")) {
            assertThat(jdbc.queryForObject("SELECT count(*) FROM amendments", Integer.class)).isZero();
        }
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void clearsEmploymentAndContactsWhileKeepingDebtorIdentityAndOtherInformation() {
        var request = request();
        request.getRespondentAccountParty().employmentDetails(null).contactDetails(null);
        var saved = service.replaceParty(930001L, "\"7\"", request).response();
        assertThat(saved.getDebtorDetailId()).isEqualTo("930301");
        assertThat(jdbc.queryForMap("""
            SELECT employer_name,employer_country_id,other_personal_information
            FROM debtor_detail WHERE debtor_detail_id=930301
            """)).containsEntry("employer_name", null).containsEntry("employer_country_id", null)
            .containsEntry("other_personal_information", "Prefers correspondence by email.");
        assertThat(saved.getRespondentAccountParty().getEmploymentDetails()).isNull();
        assertThat(saved.getRespondentAccountParty().getContactDetails()).isNull();
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void createsGenuinelyNewChildrenAndRetainsExistingAliasIdentity() {
        jdbc.update("""
            UPDATE respondent_accounts SET debtor_detail_id=NULL,third_party_contact_id=NULL
            WHERE respondent_account_id=930001
            """);
        var request = request();
        request.getRespondentAccountParty().getIndividualDetails().addAliasesItem(
            new uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAlias().sequenceNumber(2)
                .forenames("Daniel").surname("Wilson"));
        var saved = service.replaceParty(930001L, "\"7\"", request).response();
        assertThat(Long.valueOf(saved.getDebtorDetailId())).isPositive().isNotEqualTo(930301);
        assertThat(Long.valueOf(saved.getThirdPartyContactId())).isPositive().isNotEqualTo(930401);
        assertThat(saved.getRespondentAccountParty().getIndividualDetails().getAliases())
            .extracting(alias -> alias.getAliasId()).contains("930501").hasSize(2);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void unlinksSharedContactWithoutAmendingItOrBlockingUnchangedSharedParty() {
        jdbc.update("""
            UPDATE respondent_account_parties SET associated_account_id=930011
            WHERE respondent_account_party_id=930102
            """);
        jdbc.update("UPDATE respondent_accounts SET third_party_contact_id=930401 WHERE respondent_account_id=930002");
        var contact = jdbc.queryForMap("SELECT * FROM third_party_contact WHERE third_party_contact_id=930401");
        var request = request();
        request.getRespondentAccountParty().thirdPartyDetails(null);
        service.replaceParty(930001L, "\"7\"", request);
        assertThat(jdbc.queryForMap("SELECT * FROM third_party_contact WHERE third_party_contact_id=930401"))
            .isEqualTo(contact);
        assertThat(jdbc.queryForObject(
            "SELECT third_party_contact_id FROM respondent_accounts WHERE respondent_account_id=930002",
            Long.class)).isEqualTo(930401);
        var logs = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(logs.capture());
        assertThat(logs.getValue().getIndividuals().getFirst().getIdentifier()).isEqualTo("930401");
    }

    @ParameterizedTest
    @ValueSource(strings = {"initialise", "flush", "constraint", "finalise", "missing-mapping", "ambiguous-mapping",
        "version", "response", "before-commit", "deferred-commit"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void failuresRollBackAllRowsHistoryVersionAndSuppressAlteration(String stage) {
        final var before = snapshot();
        injectFailure(stage);
        var request = request();
        request.getRespondentAccountParty().getIndividualDetails().setSurname("Wilson");
        assertThatThrownBy(() -> service.replaceParty(930001L, "\"7\"", request))
            .isInstanceOf(RuntimeException.class);
        assertThat(snapshot()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void loggingFailureAfterCommitPreservesTheSuccessfulSave() {
        when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("PRIVATE_TEST_VALUE"));
        var request = request();
        request.getRespondentAccountParty().getIndividualDetails().setSurname("Wilson");
        assertThat(service.replaceParty(930001L, "\"7\"", request).version()).isEqualTo(8);
        assertThat(surname()).isEqualTo("Wilson");
        assertThat(version()).isEqualTo(8);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void competingPutsWithOneVersionProduceOneCommitAndOneConflict() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        doAnswer(call -> {
            entered.countDown();
            await(release);
            return call.callRealMethod();
        }).when(audit).initialise(930001L);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            final var first = executor.submit(() -> {
                var body = request();
                body.getRespondentAccountParty().getIndividualDetails().setSurname("Wilson");
                return service.replaceParty(930001L, "\"7\"", body);
            });
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            var secondStarted = new CountDownLatch(1);
            final var second = executor.submit(() -> {
                secondStarted.countDown();
                try {
                    service.replaceParty(930001L, "\"7\"", request());
                    return "unexpected-success";
                } catch (ResourceConflictException exception) {
                    return "conflict";
                }
            });
            assertThat(secondStarted.await(10, TimeUnit.SECONDS)).isTrue();
            release.countDown();
            assertThat(first.get(15, TimeUnit.SECONDS).version()).isEqualTo(8);
            assertThat(second.get(15, TimeUnit.SECONDS)).isEqualTo("conflict");
        } finally {
            release.countDown();
        }
        assertThat(version()).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM amendments", Integer.class)).isEqualTo(1);
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void competingRootWriterMechanicsInvalidateAPreviousPutToken() {
        // This proves the root version mechanism; the separate root PATCH endpoint is not delivered here.
        jdbc.update("""
            UPDATE respondent_accounts SET version_number=version_number+1
            WHERE respondent_account_id=930001
            """);
        var before = snapshot();
        assertThatThrownBy(() -> service.replaceParty(930001L, "\"7\"", request()))
            .isInstanceOf(ResourceConflictException.class);
        assertThat(snapshot()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    private void injectFailure(String stage) {
        switch (stage) {
            case "initialise" -> doThrow(new IllegalStateException("Test initialisation failure"))
                .when(audit).initialise(anyLong());
            case "flush" -> jdbc.execute("""
                CREATE FUNCTION public.p11786_flush_failure() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'Test entity flush failure'; END; $$;
                CREATE TRIGGER p11786_flush_failure BEFORE UPDATE ON public.parties
                FOR EACH ROW EXECUTE FUNCTION public.p11786_flush_failure();
                """);
            case "constraint" -> doAnswer(call -> {
                call.callRealMethod();
                ((PartyEntity) call.getArgument(1)).setCountryId(939999L);
                return null;
            }).when(replacementMapper).replaceParty(any(), any());
            case "finalise" -> doThrow(new IllegalStateException("Test finalisation failure"))
                .when(audit).finalise(anyLong(), anyShort(), anyString());
            case "missing-mapping", "ambiguous-mapping" -> doAnswer(call -> {
                if (stage.equals("missing-mapping")) {
                    jdbc.update("DELETE FROM amendment_fields WHERE field_code=1");
                } else {
                    jdbc.update("""
                        INSERT INTO amendment_fields SELECT 30000,data_item FROM amendment_fields
                        WHERE field_code=1
                        """);
                }
                return call.callRealMethod();
            }).when(audit).finalise(anyLong(), anyShort(), anyString());
            case "version" -> doThrow(new IllegalStateException("Test version failure"))
                .when(accounts).advanceVersion(any(), anyLong());
            case "response" -> doThrow(new IllegalStateException("Test response failure"))
                .when(responses).validate(any(RespondentAccountReplacePartyResponse.class));
            case "before-commit" -> doAnswer(call -> {
                TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        throw new IllegalStateException("Test commit failure");
                    }
                });
                return call.callRealMethod();
            }).when(audit).initialise(anyLong());
            case "deferred-commit" -> jdbc.execute("""
                CREATE FUNCTION public.p11786_commit_failure() RETURNS trigger LANGUAGE plpgsql AS $$
                BEGIN RAISE EXCEPTION 'Test deferred commit failure'; END; $$;
                CREATE CONSTRAINT TRIGGER p11786_commit_failure AFTER UPDATE ON public.parties
                DEFERRABLE INITIALLY DEFERRED FOR EACH ROW EXECUTE FUNCTION public.p11786_commit_failure();
                """);
            default -> throw new IllegalArgumentException("Unknown test stage");
        }
    }

    private List<Object> connectionIdentity() {
        var jdbcIdentity = jdbc.queryForList("SELECT pg_backend_pid(),txid_current()").getFirst();
        var jpaIdentity = (Object[]) entityManager.createNativeQuery("SELECT pg_backend_pid(),txid_current()")
            .getSingleResult();
        assertThat(jpaIdentity[0]).isEqualTo(jdbcIdentity.get("pg_backend_pid"));
        assertThat(((Number) jpaIdentity[1]).longValue()).isEqualTo(jdbcIdentity.get("txid_current"));
        return List.of(jpaIdentity);
    }

    private Map<String, Object> snapshot() {
        return Map.of("account", jdbc.queryForMap(
            "SELECT * FROM respondent_accounts WHERE respondent_account_id=930001"),
            "party", jdbc.queryForMap("SELECT * FROM parties WHERE party_id=930011"),
            "debtor", jdbc.queryForMap("SELECT * FROM debtor_detail WHERE debtor_detail_id=930301"),
            "contact", jdbc.queryForMap("SELECT * FROM third_party_contact WHERE third_party_contact_id=930401"),
            "aliases", jdbc.queryForList("SELECT * FROM aliases WHERE party_id=930011 ORDER BY alias_id"),
            "history", jdbc.queryForList("SELECT * FROM amendments ORDER BY amendment_id"));
    }

    private String surname() {
        return jdbc.queryForObject("SELECT surname FROM parties WHERE party_id=930011", String.class);
    }

    private long version() {
        return jdbc.queryForObject("SELECT version_number FROM respondent_accounts WHERE respondent_account_id=930001",
            Long.class);
    }

    private LocalDateTime timestamp() {
        return jdbc.queryForObject("SELECT last_changed_date FROM parties WHERE party_id=930011", LocalDateTime.class);
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Test coordination timed out");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Test coordination interrupted", exception);
        }
    }
}
