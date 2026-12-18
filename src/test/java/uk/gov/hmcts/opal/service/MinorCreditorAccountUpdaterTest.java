package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mapstruct.factory.Mappers;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.authorisation.MinorCreditorBankDetailsAccess;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;
import uk.gov.hmcts.opal.event.MinorCreditorAccountAlterationEvent;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateBankAccount;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateNonUkBank;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateOrganisation;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateUkBank;
import uk.gov.hmcts.opal.logging.MinorCreditorAccountAlterationLogger;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountDetailsMapper;
import uk.gov.hmcts.opal.repository.CountryRepository;
import uk.gov.hmcts.opal.repository.CreditorAccountAuditRepository;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsRepository;
import uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateFixture;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountResponseValidator;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountUpdateValidator;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;
import static uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateBankAccount.BankAccountTypeEnum.UK_BANK;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateFixture.BEFORE;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateFixture.JSON;

class MinorCreditorAccountUpdaterTest {

    private static final Instant NOW = Instant.parse("2026-12-14T12:00:00Z");
    private static final MaintenanceUser USER = new MaintenanceUser(123L, "caseworker-792", "Caseworker", "192.0.2.42");
    private static MinorCreditorAccountResponseValidator responses;

    @AfterAll
    static void releaseSchema() {
        // Release this class's compiled response schemas before the rest of the unit suite runs.
        responses = null;
    }

    private final CreditorAccountRepository accounts = mock(CreditorAccountRepository.class);
    private final CountryRepository countries = mock(CountryRepository.class);
    private final MaintenanceUserService users = mock(MaintenanceUserService.class);
    private final CreditorAccountAuditRepository audit = mock(CreditorAccountAuditRepository.class);
    private final MinorCreditorAccountDetailsRepository details = mock(MinorCreditorAccountDetailsRepository.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final List<Object> events = new ArrayList<>();
    private CreditorAccountEntity account;
    private MinorCreditorAccountUpdater updater;

    @BeforeAll
    static void loadResponseContract() throws Exception {
        responses = new MinorCreditorAccountResponseValidator(new OpenApiSchemaValidator(
            new PathMatchingResourcePatternResolver().getResources("classpath*:openapi-bundled.yaml")), JSON);
    }

    @BeforeEach
    void prepare() {
        account = MinorCreditorAccountUpdateFixture.account();
        when(accounts.findMinorCreditorById(957001L)).thenReturn(Optional.of(account));
        when(users.requireAuthorisedUser((short) 31971, ACCOUNT_MAINTENANCE)).thenReturn(USER);
        when(details.findDetails(957001L)).thenAnswer(invocation ->
            Optional.of(MinorCreditorAccountUpdateFixture.projection(account)));
        when(accounts.advanceVersionIfCurrent(eq(957001L), anyLong())).thenAnswer(invocation -> {
            long next = invocation.getArgument(1, Long.class) + 1;
            ReflectionTestUtils.setField(account, "versionNumber", next);
            return next;
        });
        updater = new MinorCreditorAccountUpdater(accounts, users,
            new MinorCreditorAccountUpdateValidator(accounts, countries, new IfMatchValidator()), audit, details,
            new MinorCreditorAccountBankDetailsReader(JSON), new MinorCreditorBankDetailsAccess(users, 987654321L),
            Mappers.getMapper(MinorCreditorAccountDetailsMapper.class), responses,
            new MinorCreditorAccountAlterationLogger(events::add), entityManager, JSON,
            Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void unchangedSaveKeepsVersionTimestampsHistoryAndEvents() throws Exception {
        var result = updater.update(957001L, "\"7\"", MinorCreditorAccountUpdateFixture.request());
        assertThat(result.version()).isEqualTo(7);
        assertThat(account.getLastChangedDate()).isEqualTo(BEFORE);
        assertThat(account.getMinorCreditorParty().getLastChangedDate()).isEqualTo(BEFORE);
        verifyNoInteractions(audit, entityManager);
        assertThat(events).isEmpty();
    }

    @Test
    void staleUnchangedSaveFailsBeforeAudit() throws Exception {
        var request = MinorCreditorAccountUpdateFixture.request();
        assertThatThrownBy(() -> updater.update(957001L, "\"6\"", request))
            .isInstanceOf(ResourceConflictException.class);
        verifyNoInteractions(audit, entityManager);
        assertThat(events).isEmpty();
    }

    @Test
    void deniedUserDoesNotGetStoredPartyDiagnostics() throws Exception {
        ReflectionTestUtils.setField(account, "minorCreditorParty", null);
        when(users.requireAuthorisedUser((short) 31971, ACCOUNT_MAINTENANCE))
            .thenThrow(new AccessDeniedException("Not permitted"));
        var request = MinorCreditorAccountUpdateFixture.request();
        assertThatThrownBy(() -> updater.update(957001L, "\"7\"", request))
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(audit, entityManager);
    }

    @Test
    void partyOnlyChangePreservesBankingAndTheCreditorTimestamp() throws Exception {
        account.setBankAccountName("Sarah Bennett");
        account.setBankSortCode("112233");
        account.setBankAccountNumber("12345678");
        account.setBankAccountReference("MAINTENANCE");
        account.setPayByBacs(false);
        var request = MinorCreditorAccountUpdateFixture.request();
        request.getMinorCreditorDetails().setBankAccountDetails(null);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");

        var result = updater.update(957001L, "\"7\"", request);

        assertThat(result.version()).isEqualTo(8);
        assertThat(account.getMinorCreditorParty().getAddressLine2()).isEqualTo("Apartment 4");
        assertThat(account.getMinorCreditorParty().getLastChangedDate())
            .isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(account.getLastChangedDate()).isEqualTo(BEFORE);
        assertThat(account.getBankSortCode()).isEqualTo("112233");
        assertThat(account.getPayByBacs()).isFalse();
        assertThat(account.getMinorCreditorParty().getPrimaryEmailAddress()).isEqualTo("synthetic@example.invalid");
        assertThat(events).hasSize(1);
        assertThat(((MinorCreditorAccountAlterationEvent) events.getFirst()).partyIds()).containsExactly(957101L);
        var order = inOrder(audit, entityManager, accounts);
        order.verify(audit).initialise(957001L);
        order.verify(entityManager).flush();
        order.verify(audit).finalise(957001L, (short) 31971, "caseworker-792");
        order.verify(accounts).advanceVersionIfCurrent(957001L, 7L);
    }

    @Test
    void accountMaintenanceChangesBankingWithoutBankViewPermission() throws Exception {
        var request = MinorCreditorAccountUpdateFixture.request();
        request.getMinorCreditorDetails().setBankAccountDetails(new MinorCreditorAccountUpdateBankAccount()
            .bankAccountType(UK_BANK).nonUkBankDetails(null).ukBankDetails(new MinorCreditorAccountUpdateUkBank()
                .accountName("Sarah Bennett").sortCode("11-22-33").accountNumber("12345678")
                .paymentReference("MAINTENANCE")));

        var result = updater.update(957001L, "\"7\"", request);

        assertThat(result.version()).isEqualTo(8);
        assertThat(account.getBankSortCode()).isEqualTo("112233");
        assertThat(account.getPayByBacs()).isTrue();
        assertThat(account.getLastChangedDate()).isEqualTo(LocalDateTime.ofInstant(NOW, ZoneOffset.UTC));
        assertThat(account.getMinorCreditorParty().getLastChangedDate()).isEqualTo(BEFORE);
        assertThat(result.response().getMinorCreditorAccountParty().getBankAccountDetails().getUkBankDetails())
            .isNull();
    }

    @Test
    void permittedConversionClearsOldNamesAndLogsTheFormerIndividual() throws Exception {
        var request = MinorCreditorAccountUpdateFixture.request();
        request.getMinorCreditorDetails().getPartyDetails().organisation(true).individualDetails(null)
            .organisationDetails(new MinorCreditorAccountUpdateOrganisation().organisationName("Willow Support Trust"));
        var result = updater.update(957001L, "\"7\"", request);
        assertThat(account.getMinorCreditorParty().getTitle()).isNull();
        assertThat(account.getMinorCreditorParty().getForenames()).isNull();
        assertThat(account.getMinorCreditorParty().getSurname()).isNull();
        assertThat(result.response().getMinorCreditorAccountParty().getPartyDetails().isOrganisation()).isTrue();
        assertThat(events).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"None or not applicable,UK Bank,true", "None or not applicable,Non-UK Bank,false",
        "UK Bank,Non-UK Bank,false", "UK Bank,None or not applicable,false", "Non-UK Bank,UK Bank,true",
        "Non-UK Bank,None or not applicable,false"})
    void bankTransitionsClearTheInactiveBranchAndDerivePaymentMethod(String before, String after, boolean bacs)
        throws Exception {
        if (before.equals("UK Bank")) {
            account.setBankAccountName("Sarah Bennett");
            account.setBankSortCode("112233");
            account.setBankAccountNumber("12345678");
            account.setBankAccountReference("MAINTENANCE");
        } else if (before.equals("Non-UK Bank")) {
            account.setNonUkBankDetail("{\"account_name\":\"Sarah Bennett\",\"payment_reference\":\"SUPPORT\"}");
        }
        var request = MinorCreditorAccountUpdateFixture.request();
        request.getMinorCreditorDetails().setBankAccountDetails(bankRequest(after));
        var result = updater.update(957001L, "\"7\"", request);
        assertThat(result.version()).isEqualTo(8);
        assertThat(account.getPayByBacs()).isEqualTo(bacs);
        assertThat(account.getBankSortCode()).isEqualTo(after.equals("UK Bank") ? "112233" : null);
        if (after.equals("Non-UK Bank")) {
            assertThat(JSON.readTree(account.getNonUkBankDetail()).get("account_name").asString())
                .isEqualTo("Sarah Bennett");
        } else {
            assertThat(account.getNonUkBankDetail()).isNull();
        }
        assertThat(result.response().getMinorCreditorAccountParty().getBankAccountDetails()
            .getBankAccountType().getValue()).isEqualTo(after);
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void unchangedBankJsonPreservesInactiveUkValuesAndThePaymentFlag(boolean partyChanged) throws Exception {
        account.setNonUkBankDetail("{\"payment_reference\":\"SUPPORT\","
            + "\"account_name\":\"Sarah Bennett\",\"iban\":null}");
        account.setBankAccountName("Previous UK holder");
        account.setBankSortCode("112233");
        account.setBankAccountNumber("12345678");
        account.setBankAccountReference("PREVIOUS");
        account.setPayByBacs(true);
        var request = MinorCreditorAccountUpdateFixture.request();
        request.getMinorCreditorDetails().setBankAccountDetails(bankRequest("Non-UK Bank"));
        if (partyChanged) {
            request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        }
        assertThat(updater.update(957001L, "\"7\"", request).version()).isEqualTo(partyChanged ? 8 : 7);
        assertThat(account.getPayByBacs()).isTrue();
        assertThat(account.getBankAccountName()).isEqualTo("Previous UK holder");
        assertThat(account.getBankSortCode()).isEqualTo("112233");
        assertThat(account.getBankAccountNumber()).isEqualTo("12345678");
        assertThat(account.getBankAccountReference()).isEqualTo("PREVIOUS");
        assertThat(account.getLastChangedDate()).isEqualTo(BEFORE);
        if (!partyChanged) {
            verifyNoInteractions(audit, entityManager);
            assertThat(events).isEmpty();
        }
    }

    @Test
    void explicitNullClearsAnOptionalValueWhileRetainingOtherPersonalDetails() throws Exception {
        account.getMinorCreditorParty().setAddressLine2("Apartment 4");
        updater.update(957001L, "\"7\"", MinorCreditorAccountUpdateFixture.request());
        assertThat(account.getMinorCreditorParty().getAddressLine2()).isNull();
        assertThat(account.getMinorCreditorParty().getDateOfBirth()).isEqualTo("1985-04-17");
        assertThat(account.getMinorCreditorParty().getPrimaryEmailAddress()).isEqualTo("synthetic@example.invalid");
    }

    @Test
    void organisationBankingDoesNotPublishAnIndividualEvent() throws Exception {
        var party = account.getMinorCreditorParty();
        party.setOrganisation(true);
        party.setTitle(null);
        party.setForenames(null);
        party.setSurname(null);
        party.setOrganisationName("Willow Support Trust");
        var request = MinorCreditorAccountUpdateFixture.request();
        request.getMinorCreditorDetails().getPartyDetails().organisation(true).individualDetails(null)
            .organisationDetails(new MinorCreditorAccountUpdateOrganisation().organisationName("Willow Support Trust"));
        request.getMinorCreditorDetails().setBankAccountDetails(bankRequest("UK Bank"));
        assertThat(updater.update(957001L, "\"7\"", request).version()).isEqualTo(8);
        assertThat(events).isEmpty();
    }

    @Test
    void legacyNullOrganisationAndEmptyOptionalTextDoNotCreateAnAmendment() throws Exception {
        account.getMinorCreditorParty().setOrganisation(null);
        account.getMinorCreditorParty().setTitle("");
        var request = MinorCreditorAccountUpdateFixture.request();
        request.getMinorCreditorDetails().getPartyDetails().getIndividualDetails().get().title(null);
        assertThat(updater.update(957001L, "\"7\"", request).version()).isEqualTo(7);
        verifyNoInteractions(audit, entityManager);
        assertThat(events).isEmpty();
    }

    private static MinorCreditorAccountUpdateBankAccount bankRequest(String type) {
        var bank = new MinorCreditorAccountUpdateBankAccount()
            .bankAccountType(MinorCreditorAccountUpdateBankAccount.BankAccountTypeEnum.fromValue(type))
            .ukBankDetails(null).nonUkBankDetails(null);
        if (type.equals("UK Bank")) {
            bank.ukBankDetails(new MinorCreditorAccountUpdateUkBank().accountName("Sarah Bennett")
                .sortCode("11-22-33").accountNumber("12345678").paymentReference("MAINTENANCE"));
        } else if (type.equals("Non-UK Bank")) {
            bank.nonUkBankDetails(new MinorCreditorAccountUpdateNonUkBank().accountName("Sarah Bennett")
                .paymentReference("SUPPORT").bicOrSwiftCode(null).iban(null).bankName(null)
                .branchCodeOrSortCode(null).accountNumber(null));
        }
        return bank;
    }
}
