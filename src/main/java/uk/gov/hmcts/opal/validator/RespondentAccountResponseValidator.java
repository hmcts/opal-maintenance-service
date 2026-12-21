package uk.gov.hmcts.opal.validator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;

@Component
@RequiredArgsConstructor
public class RespondentAccountResponseValidator {

    private final OpenApiSchemaValidator schemas;
    private final ObjectMapper json;

    public void validate(RespondentAccountAtAGlanceResponse response) {
        validate("RespondentAccountAtAGlanceResponse", response, "Invalid Respondent account summary");
    }

    public void validate(RespondentAccountHeaderResponse response) {
        validate("RespondentAccountHeaderResponse", response, "Invalid Respondent account header");
    }

    public void validate(RespondentAccountPartyResponse response) {
        validate("RespondentAccountPartyResponse", response, "Invalid Respondent account party");
    }

    public void validate(RespondentAccountReplacePartyResponse response) {
        validate("RespondentAccountReplacePartyResponse", response, "Invalid Respondent account party replacement");
    }

    public void validate(RespondentAccountUpdateResponse response) {
        validate("RespondentAccountUpdateResponse", response, "Invalid Respondent account case information");
    }

    private void validate(String schema, Object response, String safeMessage) {
        try {
            schemas.validate(schema, json.writeValueAsBytes(response));
        } catch (OpalApiException | JacksonException exception) {
            // Invalid stored data is a server error; omit payload and validation diagnostics.
            throw new IllegalStateException(safeMessage);
        }
    }
}
