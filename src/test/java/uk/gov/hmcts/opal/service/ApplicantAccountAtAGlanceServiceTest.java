package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureDisabledException;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.dto.ApplicantAccountAtAGlanceData;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantPartyEntity;
import uk.gov.hmcts.opal.exception.ApplicantAccountException;
import uk.gov.hmcts.opal.mapper.ApplicantAccountAtAGlanceMapperImpl;
import uk.gov.hmcts.opal.repository.ApplicantAccountAtAGlanceDataSource;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountAtAGlanceServiceTest {
    private final FeatureToggleApi flags = mock(FeatureToggleApi.class);
    private final ApplicantAccountAccess access = mock(ApplicantAccountAccess.class);
    private final ApplicantAccountAtAGlanceDataSource source = mock(ApplicantAccountAtAGlanceDataSource.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private ApplicantAccountAtAGlanceService service;

    @BeforeEach
    void setup() throws Exception {
        var schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
        service = new ApplicantAccountAtAGlanceService(flags, access, new ApplicantAccountAtAGlanceReader(source,
            new ApplicantAccountAtAGlanceMapperImpl(), JsonMapper.builder().build(), schemas, events,
            Clock.fixed(Instant.parse("2026-06-15T10:00:00Z"), ZoneOffset.UTC)));
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
        when(access.requireViewer()).thenReturn(new ApplicantAccountAccess.Viewer(123L, "192.0.2.1", List.of()));
        when(source.findApplicants(101L)).thenReturn(List.of(data(7L)));
    }

    @Test
    void returnsValidatedSummaryAndPublishesIdentifierOnlyEvent() {
        var result = service.getApplicantAccountAtAGlance(101L);
        assertThat(result).isNotNull();
        assertThat(result.version()).isEqualTo(7L);
        verify(events).publishEvent(any(Object.class));
    }

    @Test
    void disabledFlagDoesNotReadOrPublish() {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(101L))
            .isInstanceOf(FeatureDisabledException.class);
        verifyNoInteractions(access, source, events);
    }

    @Test
    void deniedViewerDoesNotReadOrPublish() {
        when(access.requireViewer()).thenThrow(new AccessDeniedException("Denied"));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(101L)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(source, events);
    }

    @Test
    void missingAssociationDoesNotPublish() {
        when(source.findApplicants(101L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(101L))
            .isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(events);
    }

    @Test
    void conflictingAssociationsNeverChooseOne() {
        when(source.findApplicants(101L)).thenReturn(List.of(data(7L), data(7L)));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(101L)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(events);
    }

    @Test
    void unavailableVersionDoesNotPublish() {
        when(source.findApplicants(101L)).thenReturn(List.of(data(null)));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(101L))
            .isInstanceOf(ApplicantAccountException.class);
        verifyNoInteractions(events);
    }

    @Test
    void invalidStoredRepresentationDoesNotPublishOrExposeSchemaDiagnostics() {
        var row = data(7L);
        var invalid = row.applicant().toBuilder().party(row.applicant().getParty().toBuilder()
            .surname(null).build()).build();
        when(source.findApplicants(101L)).thenReturn(List.of(new ApplicantAccountAtAGlanceData(invalid,
            301L, 201L, "R201", row.respondent(), false, false)));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(101L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid stored Applicant summary").hasNoCause();
        verifyNoInteractions(events);
    }

    @Test
    void rejectsInvalidRequestedIdBeforePersistence() {
        for (Long id : java.util.Arrays.asList(null, 0L, -1L)) {
            assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(id))
                .isInstanceOf(uk.gov.hmcts.opal.common.exception.OpalApiException.class);
        }
        verifyNoInteractions(source, events);
    }

    @Test
    void rejectsMismatchedRequestedAccountAndMissingRespondent() {
        var row = data(7L);
        when(source.findApplicants(102L)).thenReturn(List.of(row));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(102L))
            .isInstanceOf(IllegalStateException.class);
        when(source.findApplicants(101L)).thenReturn(List.of(new ApplicantAccountAtAGlanceData(row.applicant(),
            301L, 201L, "R201", null, true, true)));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(101L))
            .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(events);
    }

    @Test
    void negativeVersionDoesNotPublish() {
        when(source.findApplicants(101L)).thenReturn(List.of(data(-1L)));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(101L))
            .isInstanceOf(ApplicantAccountException.class);
        verifyNoInteractions(events);
    }

    @Test
    void deduplicatesReturnedIndividualsAndKeepsControlledMetadata() {
        var row = data(7L);
        when(source.findApplicants(101L)).thenReturn(List.of(new ApplicantAccountAtAGlanceData(row.applicant(),
            301L, 201L, "R201", row.respondent().toBuilder().id(401L).build(), true, true)));
        service.getApplicantAccountAtAGlance(101L);
        var event = org.mockito.ArgumentCaptor.forClass(
            uk.gov.hmcts.opal.event.ApplicantAccountAtAGlancePersonalDataEvent.class);
        verify(events).publishEvent(event.capture());
        assertThat(event.getValue().partyIds()).containsExactly(401L);
        assertThat(event.getValue().userId()).isEqualTo(123L);
        assertThat(event.getValue().ipAddress()).isEqualTo("192.0.2.1");
        assertThat(event.getValue().occurredAt()).isEqualTo(Instant.parse("2026-06-15T10:00:00Z"));
    }

    static ApplicantAccountAtAGlanceData data(Long version) {
        var applicant = ApplicantPartyEntity.builder().id(401L).organisation(false).forenames("Synthetic")
            .surname("Applicant").addressLine1("Synthetic address").countryId(1L).build();
        var respondent = ApplicantPartyEntity.builder().id(501L).forenames("Synthetic").surname("Respondent").build();
        return new ApplicantAccountAtAGlanceData(ApplicantCreditorEntity.builder().id(101L).accountNumber("A101")
            .versionNumber(version).party(applicant).build(), 301L, 201L, "R201", respondent, true, true);
    }
}
