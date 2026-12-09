package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.CannotCreateTransactionException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureDisabledException;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;
import uk.gov.hmcts.opal.exception.ApplicantAccountException;
import uk.gov.hmcts.opal.mapper.ApplicantAccountHeaderMapperImpl;
import uk.gov.hmcts.opal.repository.ApplicantAccountHeaderDataSource;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountHeaderServiceTest {
    private final FeatureToggleApi flags = mock(FeatureToggleApi.class);
    private final ApplicantAccountAccess access = mock(ApplicantAccountAccess.class);
    private final ApplicantAccountHeaderDataSource source = mock(ApplicantAccountHeaderDataSource.class);
    private ApplicantAccountHeaderService service;

    @BeforeEach
    void setup() throws Exception {
        var schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
        var reader = new ApplicantAccountHeaderReader(source, new ApplicantAccountHeaderMapperImpl(),
            JsonMapper.builder().build(), schemas);
        service = new ApplicantAccountHeaderService(flags, access, reader);
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
        when(source.findApplicants(101L)).thenReturn(List.of(data(101L, 7L, "L", false, true, "12.75", true)));
    }

    @Test
    void returnsDistinctIdentitiesNameOnlyStatusPayoutAndGoverningVersion() {
        var result = service.getApplicantAccountHeaderSummary(101L);
        var body = result.response();
        assertThat(result.version()).isEqualTo(7L);
        assertThat(body.getVersion()).isEqualTo(7L);
        assertThat(body.getApplicantAccountId()).isEqualTo("101");
        assertThat(body.getRespondentAccountId()).isEqualTo("201");
        assertThat(body.getApplicantAccountPartyId()).isEqualTo("301");
        assertThat(body.getPartyId()).isEqualTo("401");
        assertThat(body.getBusinessUnitId()).isEqualTo((short) 44);
        assertThat(body.getAccountNumber()).isEqualTo("SYNTHETIC101");
        assertThat(body.getPartyDetails().getIndividualDetails().getForenames()).isEqualTo("Synthetic");
        assertThat(body.getPartyDetails().getIndividualDetails().getSurname()).isEqualTo("Applicant");
        assertThat(body.getPartyDetails().getOrganisationDetails()).isNull();
        assertThat(body.getAccountStatusReference().getAccountStatusCode().getValue()).isEqualTo("L");
        assertThat(body.getAccountStatusReference().getAccountStatusDisplayName().getValue()).isEqualTo("Live");
        assertThat(body.getAwaitingPayout()).isEqualByComparingTo("12.75");
        assertThat(body.getPaymentHold()).isTrue();
        assertThat(body.getIsCreditor()).isTrue();
        assertThat(body.getHasOutstandingCaseHearing()).isFalse();
    }

    @Test
    void returnsSurnameOnlyIndividualHeaderWithGoverningVersion() {
        when(source.findApplicants(101L)).thenReturn(List.of(new ApplicantAccountHeaderData(
            101L, 201L, 301L, 401L, "SYNTHETIC101", (short) 44, 7L,
            false, null, null, "Applicant", null, "L", true, new BigDecimal("12.75"), true)));

        var result = service.getApplicantAccountHeaderSummary(101L);
        assertThat(result.version()).isEqualTo(7L);
        assertThat(result.response().getPartyDetails().getIndividualDetails().getForenames()).isNull();
        assertThat(result.response().getPartyDetails().getIndividualDetails().getSurname()).isEqualTo("Applicant");
        assertThat(result.response().getPartyDetails().getOrganisationDetails()).isNull();
    }

    @Test
    void organisationNonCreditorOmitsIndividualAndPayoutBranches() {
        when(source.findApplicants(101L)).thenReturn(List.of(data(101L, 7L, "C", true, false, null, null)));
        var body = service.getApplicantAccountHeaderSummary(101L).response();
        assertThat(body.getPartyDetails().getOrganisation()).isTrue();
        assertThat(body.getPartyDetails().getOrganisationDetails().getOrganisationName())
            .isEqualTo("Synthetic organisation");
        assertThat(body.getPartyDetails().getIndividualDetails()).isNull();
        assertThat(body.getAccountStatusReference().getAccountStatusDisplayName().getValue()).isEqualTo("Completed");
        assertThat(body.getAwaitingPayout()).isNull();
        assertThat(body.getPaymentHold()).isNull();
    }

    @Test
    void eligibleEmptyPayoutAndFalseHoldArePreserved() {
        when(source.findApplicants(101L)).thenReturn(List.of(data(101L, 0L, "L", false, true, "0.00", false)));
        var body = service.getApplicantAccountHeaderSummary(101L).response();
        assertThat(body.getAwaitingPayout()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(body.getPaymentHold()).isFalse();
    }

    @Test
    void disabledAndUnavailableFlagsPreventAdmissionAndDatabaseAccess() {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(101L))
            .isInstanceOf(FeatureDisabledException.class);
        verifyNoInteractions(access, source);
    }

    @Test
    void deniedViewerNeverAccessesPersistence() {
        when(access.requireViewer()).thenThrow(new AccessDeniedException("Denied"));
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(101L))
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(source);
    }

    @Test
    void rejectsInvalidRequestedIdentifiersBeforePersistence() {
        for (Long id : Arrays.asList(null, 0L, -1L)) {
            assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(id)).isInstanceOf(OpalApiException.class);
        }
        verifyNoInteractions(source);
    }

    @Test
    void missingAssociationReturnsSafeNotFound() {
        when(source.findApplicants(101L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(101L))
            .isInstanceOf(EntityNotFoundException.class).hasMessage("Applicant account not found");
    }

    @Test
    void ambiguousAssociationsNeverChooseAnArbitraryAccount() {
        var row = data(101L, 7L, "L", false, true, "12.75", false);
        when(source.findApplicants(101L)).thenReturn(List.of(row, row));
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(101L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Conflicting Applicant associations");
    }

    @Test
    void rejectsMismatchedStoredAccountIdentity() {
        when(source.findApplicants(101L)).thenReturn(List.of(data(102L, 7L, "L", false, true, "0", false)));
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(101L))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid stored Applicant header identity");
    }

    @Test
    void unavailableVersionsNeverInventAnEtag() {
        for (Long version : Arrays.asList(null, -1L)) {
            when(source.findApplicants(101L)).thenReturn(List.of(data(101L, version, "L", false, true, "0", false)));
            assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(101L))
                .isInstanceOf(ApplicantAccountException.class);
        }
    }

    @Test
    void invalidStoredStatusAndPayoutNeverLeakDiagnostics() {
        for (var row : List.of(data(101L, 7L, "SYNTHETIC_PRIVATE", false, true, "0", false),
            data(101L, 7L, "L", false, true, "-0.01", false),
            data(101L, 7L, "L", false, true, "0.001", false),
            data(101L, 7L, "L", false, true, null, false),
            data(101L, 7L, "L", false, true, "0", null))) {
            when(source.findApplicants(101L)).thenReturn(List.of(row));
            assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(101L))
                .isInstanceOf(IllegalStateException.class).hasMessage("Invalid stored Applicant header").hasNoCause();
        }
    }

    @Test
    void transactionAcquisitionFailureBecomesDatabaseUnavailable() {
        when(source.findApplicants(101L)).thenThrow(new CannotCreateTransactionException("SYNTHETIC_PRIVATE"));
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(101L))
            .isInstanceOf(DataAccessResourceFailureException.class)
            .hasMessage("Applicant header database is unavailable").hasNoCause();
    }

    private static ApplicantAccountHeaderData data(Long id, Long version, String status, boolean organisation,
                                                   boolean creditor, String payout, Boolean hold) {
        return new ApplicantAccountHeaderData(id, 201L, 301L, 401L, "SYNTHETIC101", (short) 44, version,
            organisation, null, organisation ? null : "Synthetic", organisation ? null : "Applicant",
            organisation ? "Synthetic organisation" : null, status, creditor,
            payout == null ? null : new BigDecimal(payout), hold);
    }
}
