package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureDisabledException;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.RequestValidationError;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;

@Service
@RequiredArgsConstructor
public class ApplicantAccountService {

    public static final String RELEASE_FLAG = "release-1c-rm-account-details";

    private final FeatureToggleApi flags;
    private final ApplicantAccountAccess access;
    private final ApplicantAccountReader reader;

    public VersionedResponse<ApplicantAccountGetResponse> getApplicantAccount(Long applicantId) {
        if (!flags.isFeatureEnabled(RELEASE_FLAG, false)) {
            throw new FeatureDisabledException("Account Details is not available");
        }
        final var viewer = access.requireViewer();
        if (applicantId == null || applicantId <= 0) {
            throw new OpalApiException(RequestValidationError.INVALID_REQUEST,
                "Account identifiers must be positive integers");
        }
        try {
            return reader.read(applicantId, viewer);
        } catch (CannotCreateTransactionException exception) {
            throw new DataAccessResourceFailureException("Applicant account database is unavailable");
        }
    }
}
