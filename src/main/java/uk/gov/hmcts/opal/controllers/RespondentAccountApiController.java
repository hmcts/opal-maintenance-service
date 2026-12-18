package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureToggle;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.generated.http.api.RespondentAccountApi;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.service.RespondentAccountService;

import java.util.Collections;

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

    @Override
    // Success must negotiate JSON separately from the generated interface's error media types.
    @GetMapping(
        value = "/respondent-accounts/{respondentAccountId}/respondent-account-party",
        produces = MediaType.APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    public ResponseEntity<RespondentAccountPartyResponse> getRespondentAccountParty(
        Long respondentAccountId
    ) {
        requireAcceptablePartyRepresentation();
        var result = respondentAccountService.getParty(respondentAccountId);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }

    private static void requireAcceptablePartyRepresentation() {
        LogUtil.getCurrentRequest().ifPresent(request -> {
            MediaType preferred = null;
            for (var range : MediaType.parseMediaTypes(Collections.list(request.getHeaders(HttpHeaders.ACCEPT)))) {
                if (!range.includes(MediaType.APPLICATION_JSON)) {
                    continue;
                }
                // A specific q=0 exclusion wins over a broader wildcard, regardless of its quality.
                if (preferred == null
                    || range.removeQualityValue().isMoreSpecific(preferred.removeQualityValue())
                    || (range.removeQualityValue().equals(preferred.removeQualityValue())
                        && range.getQualityValue() > preferred.getQualityValue())) {
                    preferred = range;
                }
            }
            if (preferred != null && preferred.getQualityValue() == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_ACCEPTABLE,
                    "The requested media type cannot be produced by the server");
            }
        });
    }
}
