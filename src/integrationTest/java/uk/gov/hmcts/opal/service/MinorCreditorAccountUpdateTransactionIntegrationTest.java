package uk.gov.hmcts.opal.service;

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
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.exception.CreditorAccountAuditException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsResponse;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.CreditorAccountAuditRepository;
import uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateDatabaseFixture;
import uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateRequests;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountResponseValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateRequests.forAccount;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false", "management.health.redis.enabled=false", "launchdarkly.enabled=false",
    "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MinorCreditorAccountUpdateTransactionIntegrationTest extends BaseIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");
    private static final LocalDateTime BEFORE = LocalDateTime.of(2026, 12, 1, 10, 0);
    @Autowired
    private MinorCreditorAccountUpdateService service;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoBean
    private MaintenanceUserService users;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;
    @MockitoSpyBean
    private CreditorAccountAuditRepository audit;
    @MockitoSpyBean
    private MinorCreditorAccountResponseValidator responses;
    private MinorCreditorAccountUpdateDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new MinorCreditorAccountUpdateDatabaseFixture(jdbc, transactions);
        fixture.reset();
        when(users.requireAuthorisedUser((short) 31971, ACCOUNT_MAINTENANCE))
            .thenReturn(new MaintenanceUser(123L, "caseworker-792", "Caseworker", "192.0.2.42"));
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void unchangedSaveDoesNotWriteOrPublish() {
        var result = service.update(957001L, "\"7\"", forAccount(957001));
        assertThat(result.version()).isEqualTo(7);
        assertThat(amendments()).isZero();
        assertThat(partyDate()).isEqualTo(BEFORE);
        assertThat(accountDate()).isEqualTo(BEFORE);
        verifyNoInteractions(logging, audit);
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void partyOnlyChangeCommitsItsHistoryVersionAndAlterationTogether() {
        var request = forAccount(957001);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        var result = service.update(957001L, "\"7\"", request);
        assertThat(result.version()).isEqualTo(8);
        assertThat(partyDate()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(accountDate()).isEqualTo(BEFORE);
        assertThat(jdbc.queryForList("SELECT field_code FROM public.amendments WHERE associated_record_id='957001'",
            Short.class)).containsExactly((short) 6);
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(captured.capture());
        assertThat(captured.getValue().getIndividuals().getFirst().getIdentifier()).isEqualTo("957101");
        assertThat(jdbc.queryForObject("SELECT version_number FROM public.creditor_accounts "
            + "WHERE creditor_account_id=957001", Long.class)).isEqualTo(8);
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void bankingOnlyChangeClearsThePreviousBranchAndUpdatesOnlyTheCreditorTimestamp() {
        var request = forAccount(957001);
        request.getMinorCreditorDetails().setBankAccountDetails(MinorCreditorAccountUpdateRequests.noBank());
        assertThat(service.update(957001L, "\"7\"", request).version()).isEqualTo(8);
        assertThat(partyDate()).isEqualTo(BEFORE);
        assertThat(accountDate()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(jdbc.queryForObject("""
            SELECT bank_account_name IS NULL AND bank_sort_code IS NULL AND bank_account_number IS NULL
                AND bank_account_reference IS NULL AND non_uk_bank_detail IS NULL AND NOT pay_by_bacs
            FROM public.creditor_accounts WHERE creditor_account_id=957001
            """, Boolean.class)).isTrue();
        assertThat(amendments()).isEqualTo(5);
    }

    @ParameterizedTest
    @ValueSource(strings = {"initialise", "flush", "finalise", "response"})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void failureRollsBackDataVersionTimestampsAndHistory(String stage) {
        if (stage.equals("initialise")) {
            doAnswer(invocation -> {
                invocation.callRealMethod();
                throw new CreditorAccountAuditException("Synthetic failure after capture");
            }).when(audit).initialise(anyLong());
        } else if (stage.equals("flush")) {
            doThrow(new CreditorAccountAuditException("Synthetic failure after entity flush"))
                .when(audit).finalise(anyLong(), anyShort(), anyString());
        } else if (stage.equals("finalise")) {
            doAnswer(invocation -> {
                invocation.callRealMethod();
                throw new CreditorAccountAuditException("Synthetic failure after finalisation");
            }).when(audit).finalise(anyLong(), anyShort(), anyString());
        } else {
            doThrow(new IllegalStateException("Synthetic response failure"))
                .when(responses).validate(any(MinorCreditorAccountDetailsResponse.class));
        }
        var request = forAccount(957001);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        assertThatThrownBy(() -> service.update(957001L, "\"7\"", request)).isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("SELECT version_number FROM public.creditor_accounts "
            + "WHERE creditor_account_id=957001", Long.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT address_line_2 FROM public.parties WHERE party_id=957101", String.class))
            .isNull();
        assertThat(partyDate()).isEqualTo(BEFORE);
        assertThat(accountDate()).isEqualTo(BEFORE);
        assertThat(amendments()).isZero();
        verifyNoInteractions(logging);
        // A new transaction on the same pool can capture a fresh snapshot after the failed save.
        doCallRealMethod().when(audit).initialise(anyLong());
        doCallRealMethod().when(audit).finalise(anyLong(), anyShort(), anyString());
        doCallRealMethod().when(responses).validate(any(MinorCreditorAccountDetailsResponse.class));
        assertThat(service.update(957001L, "\"7\"", request).version()).isEqualTo(8);
        assertThat(amendments()).isEqualTo(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void alterationWaitsForTheActualTransactionOutcome(boolean rollback) {
        var request = forAccount(957001);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            assertThat(service.update(957001L, "\"7\"", request).version()).isEqualTo(8);
            verifyNoInteractions(logging);
            if (rollback) {
                status.setRollbackOnly();
            }
        });
        if (rollback) {
            verifyNoInteractions(logging);
            assertThat(amendments()).isZero();
            assertThat(partyDate()).isEqualTo(BEFORE);
        } else {
            verify(logging).personalDataAccessLogAsync(any());
            assertThat(amendments()).isEqualTo(1);
        }
    }

    private long amendments() {
        return jdbc.queryForObject("SELECT count(*) FROM public.amendments WHERE associated_record_id='957001' "
            + "AND associated_record_type='creditor_accounts'", Long.class);
    }

    private LocalDateTime partyDate() {
        return jdbc.queryForObject("SELECT last_changed_date FROM public.parties WHERE party_id=957101",
            LocalDateTime.class);
    }

    private LocalDateTime accountDate() {
        return jdbc.queryForObject("SELECT last_changed_date FROM public.creditor_accounts "
            + "WHERE creditor_account_id=957001", LocalDateTime.class);
    }
}
