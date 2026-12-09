package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.generated.http.api.ApplicantAccountApi;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.service.ApplicantAccountService;
import uk.gov.hmcts.opal.service.ApplicantAccountHeaderService;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderSummaryResponse;
import uk.gov.hmcts.opal.service.ApplicantAccountAtAGlanceService;
import uk.gov.hmcts.opal.service.ApplicantAccountUpdateService;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountUpdateRequest;
import uk.gov.hmcts.opal.validator.OpenApiRequest;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceResponse;

@RestController
@RequiredArgsConstructor
public class ApplicantAccountApiController implements ApplicantAccountApi {

    private final ApplicantAccountService service;
    private final ApplicantAccountAtAGlanceService summaryService;
    private final ApplicantAccountHeaderService headerService;
    private final ApplicantAccountUpdateService updateService;

    @Override
    @OpenApiRequest("ApplicantAccountUpdateRequest")
    public ResponseEntity<ApplicantAccountGetResponse> updateApplicantAccount(
        String applicantAccountId, String ifMatch, ApplicantAccountUpdateRequest request
    ) {
        var result = updateService.updateApplicantAccount(applicantAccountId, ifMatch, request);
        return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
    }

    @Override
    public ResponseEntity<ApplicantAccountGetResponse> getApplicantAccount(Long applicantAccountId) {
        var result = service.getApplicantAccount(applicantAccountId);
        return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
    }

    @Override
    public ResponseEntity<ApplicantAccountAtAGlanceResponse> getApplicantAccountAtAGlance(Long applicantAccountId) {
        var result = summaryService.getApplicantAccountAtAGlance(applicantAccountId);
        return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
    }

    @Override
    public ResponseEntity<ApplicantAccountHeaderSummaryResponse> getApplicantAccountHeaderSummary(
        Long applicantAccountId
    ) {
        var result = headerService.getApplicantAccountHeaderSummary(applicantAccountId);
        return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
    }

}
