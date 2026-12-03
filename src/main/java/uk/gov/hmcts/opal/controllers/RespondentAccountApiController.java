package uk.gov.hmcts.opal.controllers;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureToggle;
import uk.gov.hmcts.opal.generated.http.api.RespondentAccountApi;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyRequest;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyResponse;
import uk.gov.hmcts.opal.service.RespondentAccountService;
import uk.gov.hmcts.opal.service.RespondentAccountPartyReplacementService;
import uk.gov.hmcts.opal.validator.OpenApiRequest;

@RestController
@RequiredArgsConstructor
public class RespondentAccountApiController implements RespondentAccountApi {

    private final RespondentAccountService respondentAccountService;
    private final RespondentAccountPartyReplacementService replacementService;

    @Override
    // The generated interface combines success/error media types; a successful Header must negotiate JSON.
    @GetMapping(value = "/respondent-accounts/{respondentAccountId}/header-summary", produces = APPLICATION_JSON_VALUE)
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

    @Override
    // Success must negotiate JSON separately from the generated interface's error media types.
    @GetMapping(
        value = "/respondent-accounts/{respondentAccountId}/respondent-account-party",
        produces = MediaType.APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    public ResponseEntity<RespondentAccountPartyResponse> getRespondentAccountParty(
        Long respondentAccountId
    ) {
        var result = respondentAccountService.getParty(respondentAccountId);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }

    @Override
    @PutMapping(
        value = "/respondent-accounts/{respondentAccountId}/respondent-account-party",
        consumes = APPLICATION_JSON_VALUE,
        produces = APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    @OpenApiRequest("RespondentAccountReplacePartyRequest")
    public ResponseEntity<RespondentAccountReplacePartyResponse> replaceRespondentAccountParty(
        Long respondentAccountId,
        String ifMatch,
        RespondentAccountReplacePartyRequest request
    ) {
        var result = replacementService.replaceParty(respondentAccountId, ifMatch, request);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }

}
