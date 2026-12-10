package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureToggle;
import uk.gov.hmcts.opal.generated.http.api.RespondentAccountApi;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.service.RespondentAccountService;

@RestController
@RequiredArgsConstructor
public class RespondentAccountApiController implements RespondentAccountApi {

    private final RespondentAccountService respondentAccountService;

    @Override
    @FeatureToggle(feature = "release-1c-rm-account-details")
    public ResponseEntity<RespondentAccountAtAGlanceResponse> getRespondentAccountAtAGlance(Long respondentAccountId) {
        var result = respondentAccountService.getAtAGlance(respondentAccountId);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }
}
