package uk.gov.hmcts.opal.validator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.NoteAddResponse;

@Component
@RequiredArgsConstructor
public class AccountNoteResponseValidator {

    private final OpenApiSchemaValidator schemas;
    private final ObjectMapper json;

    public void validate(NoteAddResponse response) {
        try {
            schemas.validate("NoteAddResponse", json.writeValueAsBytes(response));
        } catch (OpalApiException | JacksonException exception) {
            // The transaction must roll back without exposing saved note text in validation diagnostics.
            throw new IllegalStateException("Invalid saved account note");
        }
    }
}
