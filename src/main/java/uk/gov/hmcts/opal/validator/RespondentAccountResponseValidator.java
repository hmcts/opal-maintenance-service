package uk.gov.hmcts.opal.validator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;

@Component
@RequiredArgsConstructor
public class RespondentAccountResponseValidator {

    private final OpenApiSchemaValidator schemas;
    private final ObjectMapper json;

    public void validate(RespondentAccountAtAGlanceResponse response) {
        try {
            schemas.validate("RespondentAccountAtAGlanceResponse", json.writeValueAsBytes(response));
        } catch (OpalApiException | JacksonException exception) {
            // Invalid stored data is a server error; omit payload and validation diagnostics.
            throw new IllegalStateException("Invalid Respondent account summary");
        }
    }
}
