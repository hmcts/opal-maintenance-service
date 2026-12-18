package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureToggle;
import uk.gov.hmcts.opal.generated.http.api.ApplicantAccountApi;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderSummaryResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceGetResponse;
import uk.gov.hmcts.opal.exception.InvalidApplicantAccountIdException;
import uk.gov.hmcts.opal.service.ApplicantAccountSummaryService;
import uk.gov.hmcts.opal.service.ApplicantAccountService;
import uk.gov.hmcts.opal.service.ApplicantAccountAmendmentService;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountUpdateRequest;
import uk.gov.hmcts.opal.validator.OpenApiRequest;
import uk.gov.hmcts.opal.service.ApplicantAccountHeaderService;

@RestController
@RequiredArgsConstructor
public class ApplicantAccountApiController implements ApplicantAccountApi {

    private final ApplicantAccountService service;
    private final ApplicantAccountAmendmentService amendmentService;
    private final ApplicantAccountSummaryService summaryService;
    private final ApplicantAccountHeaderService headerService;

    @Override
    @FeatureToggle(feature = "release-1c-rm-account-details",
        defaultValueProperty = "launchdarkly.default-flag-values.release-1c-rm-account-details")
    @OpenApiRequest("ApplicantAccountUpdateRequest")
    public ResponseEntity<ApplicantAccountGetResponse> updateApplicantAccount(
        String applicantAccountId, String ifMatch, ApplicantAccountUpdateRequest request
    ) {
        final long id;
        try {
            id = Long.parseLong(applicantAccountId);
        } catch (NumberFormatException exception) {
            throw new InvalidApplicantAccountIdException();
        }
        if (id <= 0) {
            throw new InvalidApplicantAccountIdException();
        }
        try {
            var result = amendmentService.update(id, ifMatch, request.getApplicantDetails());
            return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
        } catch (CannotCreateTransactionException exception) {
            throw new DataAccessResourceFailureException("Opal database is currently unavailable");
        }
    }

    @Override
    @FeatureToggle(feature = "release-1c-rm-account-details",
        defaultValueProperty = "launchdarkly.default-flag-values.release-1c-rm-account-details")
    public ResponseEntity<ApplicantAccountGetResponse> getApplicantAccount(Long applicantAccountId) {
        var result = service.getApplicantAccount(applicantAccountId);
        return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
    }

    @Override
    @FeatureToggle(feature = "release-1c-rm-account-details",
        defaultValueProperty = "launchdarkly.default-flag-values.release-1c-rm-account-details")
    public ResponseEntity<ApplicantAccountAtAGlanceGetResponse> getApplicantAccountAtAGlance(
        String applicantAccountId) {
        final long id;
        try {
            id = Long.parseLong(applicantAccountId);
        } catch (NumberFormatException exception) {
            throw new InvalidApplicantAccountIdException();
        }
        if (id <= 0) {
            throw new InvalidApplicantAccountIdException();
        }
        try {
            var result = summaryService.getApplicantAccountAtAGlance(id);
            return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
        } catch (CannotCreateTransactionException exception) {
            throw new DataAccessResourceFailureException("Opal database is currently unavailable");
        }
    }

    @Override
    @FeatureToggle(feature = "release-1c-rm-account-details",
        defaultValueProperty = "launchdarkly.default-flag-values.release-1c-rm-account-details")
    public ResponseEntity<ApplicantAccountHeaderSummaryResponse> getApplicantAccountHeaderSummary(
        String applicantAccountId) {
        if (applicantAccountId == null || !applicantAccountId.matches("^[1-9][0-9]{0,18}$")) {
            throw new InvalidApplicantAccountIdException();
        }
        final long id;
        try {
            id = Long.parseLong(applicantAccountId);
        } catch (NumberFormatException exception) {
            throw new InvalidApplicantAccountIdException();
        }
        try {
            var result = headerService.getApplicantAccountHeaderSummary(id);
            return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
        } catch (CannotCreateTransactionException exception) {
            throw new DataAccessResourceFailureException("Opal database is currently unavailable");
        }
    }

}
