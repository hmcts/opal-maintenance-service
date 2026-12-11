package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.authorisation.MinorCreditorBankDetailsAccess;
import uk.gov.hmcts.opal.event.AccountConsultationEvent;
import uk.gov.hmcts.opal.logging.ConsultationLogger;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountHeaderMapper;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountDetailsMapper;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountAtAGlanceMapper;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountAtAGlanceRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountAtAGlanceProjection;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountHeaderProjection;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountHeaderRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsRepository;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountResponseValidator;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;
import static uk.gov.hmcts.opal.event.AccountParticipantCategory.MINOR_CREDITOR;
import static uk.gov.hmcts.opal.event.AccountParticipantCategory.RESPONDENT;

class MinorCreditorAccountServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
    private static final MaintenanceUser USER = new MaintenanceUser(42L, "BUU-42", "Example User", "192.0.2.101");
    private static MinorCreditorAccountResponseValidator validator;
    private final MinorCreditorAccountHeaderRepository repository = mock(MinorCreditorAccountHeaderRepository.class);
    private final MaintenanceUserService users = mock(MaintenanceUserService.class);
    private final MinorCreditorAccountHeaderMapper mapper =
        spy(Mappers.getMapper(MinorCreditorAccountHeaderMapper.class));
    private final List<Object> events = new ArrayList<>();
    private final ConsultationLogger consultations = new ConsultationLogger(events::add);
    private final MinorCreditorAccountAtAGlanceRepository summaryRepository =
        mock(MinorCreditorAccountAtAGlanceRepository.class);
    private final MinorCreditorAccountAtAGlanceMapper summaryMapper =
        spy(Mappers.getMapper(MinorCreditorAccountAtAGlanceMapper.class));
    private MinorCreditorAccountService service;

    @BeforeAll
    static void loadSchema() throws IOException {
        validator = new MinorCreditorAccountResponseValidator(new OpenApiSchemaValidator(
            new PathMatchingResourcePatternResolver().getResources("classpath*:openapi-bundled.yaml")),
            JsonMapper.builder().build());
    }

    @BeforeEach
    void setUp() {
        service = new MinorCreditorAccountService(repository, users, mapper, validator, consultations,
            Clock.fixed(NOW, ZoneOffset.UTC), summaryRepository, summaryMapper,
            mock(MinorCreditorAccountDetailsRepository.class), mock(MinorCreditorAccountDetailsMapper.class),
            mock(MinorCreditorAccountBankDetailsReader.class), mock(MinorCreditorBankDetailsAccess.class));
        when(users.requireAuthorisedUser((short) 31004, SEARCH_AND_VIEW_ACCOUNTS)).thenReturn(USER);
    }

    @Test
    void missingAccountDoesNotCheckPermissionOrPublish() {
        when(repository.findHeaders(940001L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.getHeaderSummary(940001L))
            .isInstanceOf(EntityNotFoundException.class).hasMessage("Minor Creditor account not found");
        verifyNoInteractions(users, mapper);
        assertThat(events).isEmpty();
    }

    @Test
    void owningBusinessUnitDenialPrecedesAmbiguousAndInvalidRowDiagnostics() {
        var values = values();
        values.put("versionNumber", null);
        var row = projection(values);
        when(repository.findHeaders(940001L)).thenReturn(List.of(row, row));
        when(users.requireAuthorisedUser((short) 31004, SEARCH_AND_VIEW_ACCOUNTS))
            .thenThrow(new AccessDeniedException("Denied"));
        assertThatThrownBy(() -> service.getHeaderSummary(940001L)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(mapper);
        assertThat(events).isEmpty();
    }

    @Test
    void ambiguousRowsFailAfterPermissionCheck() {
        var row = projection(values());
        when(repository.findHeaders(940001L)).thenReturn(List.of(row, row));
        assertThatThrownBy(() -> service.getHeaderSummary(940001L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Minor Creditor header is ambiguous");
        verify(users).requireAuthorisedUser((short) 31004, SEARCH_AND_VIEW_ACCOUNTS);
        verifyNoInteractions(mapper);
        assertThat(events).isEmpty();
    }

    @Test
    void missingVersionFailsBeforeMappingOrPublication() {
        var values = values();
        values.put("versionNumber", null);
        when(repository.findHeaders(940001L)).thenReturn(List.of(projection(values)));
        assertThatThrownBy(() -> service.getHeaderSummary(940001L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Minor Creditor header has no governing version");
        verifyNoInteractions(mapper);
        assertThat(events).isEmpty();
    }

    @Test
    void invalidStoredResponseDoesNotPublish() {
        var values = values();
        values.put("surname", null);
        when(repository.findHeaders(940001L)).thenReturn(List.of(projection(values)));
        assertThatThrownBy(() -> service.getHeaderSummary(940001L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid Minor Creditor account header");
        assertThat(events).isEmpty();
    }

    @Test
    void mappingFailureDoesNotPublish() {
        var row = projection(values());
        when(repository.findHeaders(940001L)).thenReturn(List.of(row));
        doThrow(new IllegalStateException("Mapping failed")).when(mapper).toResponse(row);
        assertThatThrownBy(() -> service.getHeaderSummary(940001L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Mapping failed");
        assertThat(events).isEmpty();
    }

    @Test
    void individualReturnsMappedResponseStoredVersionAndOneResponseBasedConsultation() {
        when(repository.findHeaders(940001L)).thenReturn(List.of(projection(values())));
        var result = service.getHeaderSummary(940001L);
        assertThat(result.version()).isEqualTo(7L);
        assertThat(result.response().getCreditorAccountId()).isEqualTo("940001");
        assertThat(result.response().getPartyDetails().getPartyId()).isEqualTo("940011");
        assertThat(result.response().getAwaitingPayout()).isEqualByComparingTo("125.35");
        verify(repository).findHeaders(940001L);
        verifyNoMoreInteractions(repository);
        assertThat(events).singleElement().isInstanceOfSatisfying(AccountConsultationEvent.class, event -> {
            assertThat(event.participantIdsByCategory())
                .containsExactlyEntriesOf(Map.of(MINOR_CREDITOR, List.of(940011L)));
            assertThat(event.userId()).isEqualTo(42L);
            assertThat(event.ipAddress()).isEqualTo("192.0.2.101");
            assertThat(event.occurredAt()).isEqualTo(NOW);
        });
    }

    @Test
    void organisationReturnsNoIndividualAndPublishesNothing() {
        var values = values();
        values.put("organisation", true);
        values.put("organisationName", "Meridian Support Foundation");
        when(repository.findHeaders(940001L)).thenReturn(List.of(projection(values)));
        var result = service.getHeaderSummary(940001L);
        assertThat(result.response().getPartyDetails().getIndividualDetails()).isNull();
        assertThat(result.response().getPartyDetails().getOrganisationDetails().getOrganisationName())
            .isEqualTo("Meridian Support Foundation");
        assertThat(events).isEmpty();
    }


    @Test
    void summaryReturnsStoredVersionAndBothConsultationCategories() {
        when(summaryRepository.findSummaries(940001L)).thenReturn(List.of(summaryProjection(summaryValues())));

        var result = service.getAtAGlance(940001L);

        assertThat(result.version()).isEqualTo(7L);
        assertThat(result.response().getCreditorAccountId()).isEqualTo("940001");
        assertThat(result.response().getRespondentIndividualDetails().isRestrictPersonalInformation()).isFalse();
        verify(summaryRepository).findSummaries(940001L);
        verifyNoMoreInteractions(summaryRepository);
        assertThat(events).singleElement().isInstanceOfSatisfying(AccountConsultationEvent.class, event -> {
            assertThat(event.participantIdsByCategory()).containsExactlyInAnyOrderEntriesOf(
                Map.of(MINOR_CREDITOR, List.of(940011L), RESPONDENT, List.of(930111L)));
            assertThat(event.userId()).isEqualTo(42L);
            assertThat(event.ipAddress()).isEqualTo("192.0.2.101");
            assertThat(event.occurredAt()).isEqualTo(NOW);
        });
    }

    @Test
    void summaryNotFoundDoesNotAuthoriseMapOrPublish() {
        assertThatThrownBy(() -> service.getAtAGlance(940099L)).isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(users, summaryMapper);
        assertThat(events).isEmpty();
    }

    @Test
    void summaryRejectsAmbiguityAfterAuthorisation() {
        var row = summaryProjection(summaryValues());
        when(summaryRepository.findSummaries(940001L)).thenReturn(List.of(row, row));

        assertThatThrownBy(() -> service.getAtAGlance(940001L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Minor Creditor summary is ambiguous");
        verify(users).requireAuthorisedUser((short) 31004, SEARCH_AND_VIEW_ACCOUNTS);
        verifyNoInteractions(summaryMapper);
        assertThat(events).isEmpty();
    }

    @Test
    void summaryDenialPrecedesStoredAmbiguity() {
        var row = summaryProjection(summaryValues());
        when(summaryRepository.findSummaries(940001L)).thenReturn(List.of(row, row));
        when(users.requireAuthorisedUser((short) 31004, SEARCH_AND_VIEW_ACCOUNTS))
            .thenThrow(new AccessDeniedException("Denied"));

        assertThatThrownBy(() -> service.getAtAGlance(940001L)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(summaryMapper);
        assertThat(events).isEmpty();
    }

    @Test
    void invalidSummaryDoesNotPublishAConsultation() {
        var values = summaryValues();
        values.put("respondentSurname", null);
        when(summaryRepository.findSummaries(940001L)).thenReturn(List.of(summaryProjection(values)));

        assertThatThrownBy(() -> service.getAtAGlance(940001L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid Minor Creditor account summary");
        assertThat(events).isEmpty();
    }

    @Test
    void summaryMappingFailureDoesNotPublish() {
        var row = summaryProjection(summaryValues());
        when(summaryRepository.findSummaries(940001L)).thenReturn(List.of(row));
        doThrow(new IllegalStateException("Mapping failed")).when(summaryMapper).toResponse(row);

        assertThatThrownBy(() -> service.getAtAGlance(940001L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Mapping failed");
        assertThat(events).isEmpty();
    }

    private static MinorCreditorAccountAtAGlanceProjection summaryProjection(Map<String, Object> values) {
        return new SpelAwareProxyProjectionFactory().createProjection(
            MinorCreditorAccountAtAGlanceProjection.class, values);
    }

    private static Map<String, Object> summaryValues() {
        var values = values();
        values.put("addressLine1", "12 Orchard Way");
        values.put("countryId", 1L);
        values.put("countryName", "United Kingdom");
        values.put("payByBacs", true);
        values.put("respondentAccountId", 930101L);
        values.put("respondentAccountNumber", "26000101A");
        values.put("respondentPartyId", 930111L);
        values.put("respondentForenames", "Daniel");
        values.put("respondentSurname", "Hayes");
        values.put("respondentRestrictPersonalInformation", false);
        return values;
    }

    private static MinorCreditorAccountHeaderProjection projection(Map<String, Object> values) {
        return new SpelAwareProxyProjectionFactory().createProjection(
            MinorCreditorAccountHeaderProjection.class, values);
    }

    private static Map<String, Object> values() {
        var values = new HashMap<String, Object>();
        values.put("creditorAccountId", 940001L);
        values.put("partyId", 940011L);
        values.put("versionNumber", 7L);
        values.put("businessUnitId", (short) 31004);
        values.put("businessUnitCode", "MC01");
        values.put("businessUnitName", "Example Minor Creditor Unit");
        values.put("accountNumber", "26000001D");
        values.put("organisation", false);
        values.put("forenames", "Sarah");
        values.put("surname", "Walker");
        values.put("awaitingPayout", new BigDecimal("125.35"));
        values.put("paymentHold", false);
        return values;
    }
}
