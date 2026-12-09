package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureDisabledException;
import uk.gov.hmcts.opal.exception.RequestValidationError;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceResponse;

@Service
@RequiredArgsConstructor
public class ApplicantAccountAtAGlanceService {
    private final FeatureToggleApi flags;
    private final ApplicantAccountAccess access;
    private final ApplicantAccountAtAGlanceReader reader;

    public VersionedResponse<ApplicantAccountAtAGlanceResponse> getApplicantAccountAtAGlance(Long id) {
        if (!flags.isFeatureEnabled(ApplicantAccountService.RELEASE_FLAG, false)) {
            throw new FeatureDisabledException("Account Details is not available");
        }
        var viewer = access.requireViewer();
        if (id == null || id <= 0) {
            throw new OpalApiException(RequestValidationError.INVALID_REQUEST,
                "Account identifiers must be positive integers");
        }
        try {
            return reader.read(id, viewer);
        } catch (CannotCreateTransactionException exception) {
            throw new DataAccessResourceFailureException("Applicant summary database is unavailable");
        }
    }
}
