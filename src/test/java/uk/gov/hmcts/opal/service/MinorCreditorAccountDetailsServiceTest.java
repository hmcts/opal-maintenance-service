package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.authorisation.MinorCreditorBankDetailsAccess;
import uk.gov.hmcts.opal.event.AccountConsultationEvent;
import uk.gov.hmcts.opal.event.AccountParticipantCategory;
import uk.gov.hmcts.opal.logging.ConsultationLogger;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountAtAGlanceMapper;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountDetailsMapper;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountHeaderMapper;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountAtAGlanceRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountHeaderRepository;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountResponseValidator;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountDetailsFixture.projection;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountDetailsFixture.values;

class MinorCreditorAccountDetailsServiceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-12-11T12:00:00Z");
    private static final MaintenanceUser USER = new MaintenanceUser(123L, "BUU-1", "Synthetic Viewer", "192.0.2.101");
    private static MinorCreditorAccountResponseValidator validator;
    private final MinorCreditorAccountDetailsRepository repository = mock(MinorCreditorAccountDetailsRepository.class);
    private final MaintenanceUserService users = mock(MaintenanceUserService.class);
    private final MinorCreditorBankDetailsAccess bankAccess = mock(MinorCreditorBankDetailsAccess.class);
    private final List<Object> events = new ArrayList<>();
    private MinorCreditorAccountService service;

    @BeforeAll
    static void loadSchema() throws IOException {
        validator = new MinorCreditorAccountResponseValidator(new OpenApiSchemaValidator(
            new PathMatchingResourcePatternResolver().getResources("classpath*:openapi-bundled.yaml")), JSON);
    }

    @BeforeEach
    void setUp() {
        service = new MinorCreditorAccountService(mock(MinorCreditorAccountHeaderRepository.class), users,
            mock(MinorCreditorAccountHeaderMapper.class), validator, new ConsultationLogger(events::add),
            Clock.fixed(NOW, ZoneOffset.UTC), mock(MinorCreditorAccountAtAGlanceRepository.class),
            mock(MinorCreditorAccountAtAGlanceMapper.class), repository,
            Mappers.getMapper(MinorCreditorAccountDetailsMapper.class), new MinorCreditorAccountBankDetailsReader(JSON),
            bankAccess);
        when(users.requireAuthorisedUser((short) 31004, SEARCH_AND_VIEW_ACCOUNTS)).thenReturn(USER);
    }

    @Test
    void missingAccountDoesNotCheckGrantsOrLogConsultation() {
        when(repository.findDetails(956001L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.getDetails(956001L)).isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(users, bankAccess);
        assertThat(events).isEmpty();
    }

    @Test
    void permittedDetailsUseTheStoredVersionAndLogTheIndividualCreditorParty() throws IOException {
        when(repository.findDetails(956001L)).thenReturn(Optional.of(projection(values())));
        when(bankAccess.canView((short) 31004)).thenReturn(true);

        var result = service.getDetails(956001L);

        try (var input = getClass().getResourceAsStream("/account-details/minor-creditor-details.json")) {
            assertThat(JSON.readTree(JSON.writeValueAsBytes(result.response()))).isEqualTo(JSON.readTree(input));
        }
        assertThat(result.version()).isEqualTo(7L);
        verify(bankAccess).canView((short) 31004);
        assertThat(events).hasSize(1);
        var event = (AccountConsultationEvent) events.getFirst();
        assertThat(event.participantIdsByCategory())
            .containsOnlyKeys(AccountParticipantCategory.MINOR_CREDITOR)
            .containsEntry(AccountParticipantCategory.MINOR_CREDITOR, List.of(956011L));
        assertThat(event.userId()).isEqualTo(123L);
        assertThat(event.ipAddress()).isEqualTo("192.0.2.101");
        assertThat(event.occurredAt()).isEqualTo(NOW);
    }

    @Test
    void bankDenialWithholdsIncompleteBankingInsteadOfRejectingTheRead() {
        var values = values();
        values.remove("bankAccountReference");
        when(repository.findDetails(956001L)).thenReturn(Optional.of(projection(values)));
        var bank = service.getDetails(956001L).response().getMinorCreditorAccountParty().getBankAccountDetails();
        assertThat(bank.getBankAccountType().getValue()).isEqualTo("UK Bank");
        assertThat(bank.getUkBankDetails()).isNull();
        assertThat(events).hasSize(1);
    }

    @Test
    void readDenialPrecedesBankPreparationAndInvalidStoredDataDiagnostics() {
        var values = values();
        values.remove("versionNumber");
        values.put("nonUkBankDetail", "SYNTHETIC_PRIVATE_INVALID_JSON");
        when(repository.findDetails(956001L)).thenReturn(Optional.of(projection(values)));
        when(users.requireAuthorisedUser((short) 31004, SEARCH_AND_VIEW_ACCOUNTS))
            .thenThrow(new AccessDeniedException("Denied"));
        assertThatThrownBy(() -> service.getDetails(956001L)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(bankAccess);
        assertThat(events).isEmpty();
    }

    @Test
    void invalidRequiredStoredDataFailsSafelyWithoutAConsultation() {
        var values = values();
        values.remove("versionNumber");
        when(repository.findDetails(956001L)).thenReturn(Optional.of(projection(values)));
        assertThatThrownBy(() -> service.getDetails(956001L)).isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid Minor Creditor account details").hasNoCause();
        assertThat(events).isEmpty();
    }

    @Test
    void organisationBankDetailsDoNotCreateAnIndividualConsultation() {
        var values = values();
        values.put("organisation", true);
        values.put("organisationName", "Meridian Support Foundation");
        when(repository.findDetails(956001L)).thenReturn(Optional.of(projection(values)));
        when(bankAccess.canView((short) 31004)).thenReturn(true);
        assertThat(service.getDetails(956001L).response().getMinorCreditorAccountParty().getBankAccountDetails()
            .getUkBankDetails().getAccountName()).isEqualTo("Helen Carter");
        assertThat(events).isEmpty();
    }
}
