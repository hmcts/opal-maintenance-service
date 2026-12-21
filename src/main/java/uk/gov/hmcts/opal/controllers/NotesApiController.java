package uk.gov.hmcts.opal.controllers;

import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureToggle;
import uk.gov.hmcts.opal.generated.http.api.NotesApi;
import uk.gov.hmcts.opal.generated.model.NoteAddRequest;
import uk.gov.hmcts.opal.generated.model.NoteAddResponse;
import uk.gov.hmcts.opal.service.AccountNoteService;
import uk.gov.hmcts.opal.validator.OpenApiRequest;

import static org.springframework.http.MediaType.APPLICATION_JSON_VALUE;

@RestController
@RequiredArgsConstructor
public class NotesApiController implements NotesApi {

    private final AccountNoteService service;

    @Override
    @PostMapping(value = "/notes", consumes = APPLICATION_JSON_VALUE, produces = APPLICATION_JSON_VALUE)
    @FeatureToggle(feature = "release-1c-rm-account-details")
    @OpenApiRequest("NoteAddRequest")
    public ResponseEntity<NoteAddResponse> addNote(Short businessUnitId, String ifMatch, NoteAddRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(service.addNote(businessUnitId, ifMatch, request));
    }
}
