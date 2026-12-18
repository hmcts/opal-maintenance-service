package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureToggle;
import uk.gov.hmcts.opal.generated.http.api.ApplicantAccountApi;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.service.ApplicantAccountService;

@RestController
@RequiredArgsConstructor
public class ApplicantAccountApiController implements ApplicantAccountApi {

    private final ApplicantAccountService service;

    @Override
    @FeatureToggle(feature = "release-1c-rm-account-details",
        defaultValueProperty = "launchdarkly.default-flag-values.release-1c-rm-account-details")
    public ResponseEntity<ApplicantAccountGetResponse> getApplicantAccount(Long applicantAccountId) {
        var result = service.getApplicantAccount(applicantAccountId);
        return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
    }
}
