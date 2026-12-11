package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.generated.http.api.MajorCreditorAccountApi;
import uk.gov.hmcts.opal.generated.model.MajorCreditorAccountHeaderSummaryResponse;
import uk.gov.hmcts.opal.service.MajorCreditorAccountHeaderService;

@RestController
@RequiredArgsConstructor
public class MajorCreditorAccountApiController implements MajorCreditorAccountApi {
    private final MajorCreditorAccountHeaderService headerService;

    @Override
    public ResponseEntity<MajorCreditorAccountHeaderSummaryResponse> getMajorCreditorAccountHeaderSummary(
        Long creditorAccountId
    ) {
        var result = headerService.getMajorCreditorAccountHeaderSummary(creditorAccountId);
        return ResponseEntity.ok().eTag(Long.toString(result.version())).body(result.response());
    }
}
