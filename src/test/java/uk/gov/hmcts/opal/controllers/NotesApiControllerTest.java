package uk.gov.hmcts.opal.controllers;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.generated.model.NoteAddRequest;
import uk.gov.hmcts.opal.generated.model.NoteAddResponse;
import uk.gov.hmcts.opal.service.AccountNoteService;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class NotesApiControllerTest {

    @Test
    void returnsTheCreatedRepresentationWithoutAnAccountEtagOrInventedReadLocation() {
        var service = mock(AccountNoteService.class);
        var request = new NoteAddRequest();
        var saved = new NoteAddResponse().noteId("45").recordId("958001")
            .recordType(NoteAccountType.RESPONDENT_ACCOUNT).noteType(NoteAddResponse.NoteTypeEnum.NT)
            .noteText("Please telephone.").postedBy("BUU-1").postedByName("David Morgan")
            .postedDate(OffsetDateTime.parse("2026-12-15T10:30:00Z"));
        when(service.addNote((short) 31981, "\"7\"", request)).thenReturn(saved);

        var result = new NotesApiController(service).addNote((short) 31981, "\"7\"", request);

        assertThat(result.getStatusCode().value()).isEqualTo(201);
        assertThat(result.getBody()).isEqualTo(saved);
        assertThat(result.getHeaders().getETag()).isNull();
        assertThat(result.getHeaders().getLocation()).isNull();
    }
}
