package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureToggle;
import uk.gov.hmcts.opal.generated.http.api.MinorCreditorAccountApi;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateRequest;
import uk.gov.hmcts.opal.service.MinorCreditorAccountService;
import uk.gov.hmcts.opal.service.MinorCreditorAccountUpdateService;
import uk.gov.hmcts.opal.validator.OpenApiRequest;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@RestController
@RequiredArgsConstructor
public class MinorCreditorAccountApiController implements MinorCreditorAccountApi {

    private final MinorCreditorAccountService service;
    private final MinorCreditorAccountUpdateService updateService;

    @Override
    @PatchMapping(value = "/minor-creditor-accounts/{creditorAccountId}",
        produces = APPLICATION_JSON_VALUE, consumes = APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    @OpenApiRequest("MinorCreditorAccountUpdateRequest")
    public ResponseEntity<MinorCreditorAccountDetailsResponse> updateMinorCreditorAccount(
        Long creditorAccountId, String ifMatch, MinorCreditorAccountUpdateRequest request
    ) {
        var result = updateService.update(creditorAccountId, ifMatch, request);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }

    @Override
    @GetMapping(value = "/minor-creditor-accounts/{creditorAccountId}", produces = APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    public ResponseEntity<MinorCreditorAccountDetailsResponse> getMinorCreditorAccount(Long creditorAccountId) {
        var result = service.getDetails(creditorAccountId);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }

    @Override
    // Negotiate successful JSON separately from the generated interface's Problem JSON media type.
    @GetMapping(value = "/minor-creditor-accounts/{creditorAccountId}/header-summary",
        produces = APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    public ResponseEntity<MinorCreditorAccountHeaderResponse> getMinorCreditorAccountHeaderSummary(
        Long creditorAccountId
    ) {
        var result = service.getHeaderSummary(creditorAccountId);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }

    @Override
    @GetMapping(value = "/minor-creditor-accounts/{creditorAccountId}/at-a-glance",
        produces = APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    public ResponseEntity<MinorCreditorAccountAtAGlanceResponse> getMinorCreditorAccountAtAGlance(
        Long creditorAccountId
    ) {
        var result = service.getAtAGlance(creditorAccountId);
        return ResponseEntity.ok()
            .eTag(Long.toString(result.version()))
            .body(result.response());
    }
}
