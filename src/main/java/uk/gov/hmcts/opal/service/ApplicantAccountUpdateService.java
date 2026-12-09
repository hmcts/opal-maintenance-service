package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureDisabledException;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.RequestValidationError;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountUpdateRequest;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

@Service
@RequiredArgsConstructor
public class ApplicantAccountUpdateService {
    private final FeatureToggleApi flags;
    private final IfMatchValidator versions;
    private final ApplicantAccountUpdater updater;

    public VersionedResponse<ApplicantAccountGetResponse> updateApplicantAccount(
        String applicantAccountId, String ifMatch, ApplicantAccountUpdateRequest request
    ) {
        if (!flags.isFeatureEnabled(ApplicantAccountService.RELEASE_FLAG, false)) {
            throw new FeatureDisabledException("Account Details is not available");
        }
        Long id = identifier(applicantAccountId);
        long version = versions.parseIfMatch(ifMatch);
        try {
            return updater.update(id, version, request);
        } catch (CannotCreateTransactionException exception) {
            throw new DataAccessResourceFailureException("Applicant amendment database is unavailable");
        }
    }

    private static Long identifier(String value) {
        try {
            if (value != null && value.matches("[1-9][0-9]*")) {
                return Long.valueOf(value);
            }
        } catch (NumberFormatException exception) {
            // Do not expose the caller's identifier in binding diagnostics.
        }
        throw new OpalApiException(RequestValidationError.INVALID_REQUEST,
            "Account identifiers must be positive integers within range");
    }
}
