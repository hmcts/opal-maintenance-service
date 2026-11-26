package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureToggle;
import uk.gov.hmcts.opal.generated.http.api.RespondentAccountApi;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;
import uk.gov.hmcts.opal.service.RespondentAccountService;

@RestController
@RequiredArgsConstructor
public class RespondentAccountApiController implements RespondentAccountApi {

    private final RespondentAccountService respondentAccountService;

    @Override
    // The generated interface combines success/error media types; a successful Header must negotiate JSON.
    @GetMapping(value = "/respondent-accounts/{respondentAccountId}/header-summary",
        produces = MediaType.APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    public ResponseEntity<RespondentAccountHeaderResponse> getRespondentAccountHeaderSummary(Long respondentAccountId) {
        var result = respondentAccountService.getHeaderSummary(respondentAccountId);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }

    @Override
    @FeatureToggle(feature = "release-1c-rm-account-details")
    public ResponseEntity<RespondentAccountAtAGlanceResponse> getRespondentAccountAtAGlance(Long respondentAccountId) {
        var result = respondentAccountService.getAtAGlance(respondentAccountId);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }
}
