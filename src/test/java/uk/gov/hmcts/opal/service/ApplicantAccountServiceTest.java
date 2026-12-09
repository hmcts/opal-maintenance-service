package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureDisabledException;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.entity.ApplicantRelationshipEntity;
import uk.gov.hmcts.opal.mapper.ApplicantAccountGetMapperImpl;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;
import uk.gov.hmcts.opal.repository.ApplicantAliasRepository;
import uk.gov.hmcts.opal.repository.ApplicantRelationshipRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountServiceTest {

    private final FeatureToggleApi flags = mock(FeatureToggleApi.class);
    private final ApplicantAccountAccess access = mock(ApplicantAccountAccess.class);
    private final ApplicantRelationshipRepository relationships = mock(ApplicantRelationshipRepository.class);
    private final ApplicantAccountRepository accounts = mock(ApplicantAccountRepository.class);
    private final ApplicantAliasRepository aliases = mock(ApplicantAliasRepository.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final ApplicantAccountService service = new ApplicantAccountService(flags, access,
        new ApplicantAccountReader(relationships,
        accounts, aliases, new ApplicantAccountGetMapperImpl(), JsonMapper.builder().build(), events,
        Clock.fixed(Instant.parse("2026-11-27T10:00:00Z"), ZoneOffset.UTC), mock(OpenApiSchemaValidator.class)));

    @BeforeEach
    void enableFeature() {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
        when(access.requireViewer()).thenReturn(new ApplicantAccountAccess.Viewer(123L, "192.0.2.1", List.of()));
    }

    @Test
    void disabledFlagStopsBeforeAnyAccountReadOrEvent() {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
        assertThatThrownBy(() -> service.getApplicantAccount(101L))
            .isInstanceOf(FeatureDisabledException.class);
        verifyNoInteractions(access, relationships, accounts, aliases, events);
    }

    @Test
    void conflictingApplicantAssociationsNeverChooseAnArbitraryRelationship() {
        when(relationships.findApplicants(101L)).thenReturn(List.of(relationship(1L), relationship(2L)));
        assertThatThrownBy(() -> service.getApplicantAccount(101L))
            .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(accounts, aliases, events);
    }

    @Test
    void deniedViewerDoesNotReadOrPublish() {
        when(access.requireViewer()).thenThrow(new org.springframework.security.access.AccessDeniedException("Denied"));
        assertThatThrownBy(() -> service.getApplicantAccount(101L))
            .isInstanceOf(org.springframework.security.access.AccessDeniedException.class);
        verifyNoInteractions(relationships, accounts, aliases, events);
    }

    private static ApplicantRelationshipEntity relationship(long id) {
        return ApplicantRelationshipEntity.builder().id(id).respondentAccountId(201L)
            .associatedAccountId(101L).associationType("Applicant").build();
    }
}
