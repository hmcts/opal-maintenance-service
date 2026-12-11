package uk.gov.hmcts.opal.validator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderResponse;

@Component
@RequiredArgsConstructor
public class MinorCreditorAccountResponseValidator {

    private final OpenApiSchemaValidator schemas;
    private final ObjectMapper json;

    public void validate(MinorCreditorAccountDetailsResponse response) {
        try {
            schemas.validate("MinorCreditorAccountDetailsResponse", json.writeValueAsBytes(response));
        } catch (OpalApiException | JacksonException exception) {
            // Required stored data and bank values must not escape in schema/parser diagnostics or exception causes.
            throw new IllegalStateException("Invalid Minor Creditor account details");
        }
    }

    public void validate(MinorCreditorAccountHeaderResponse response) {
        try {
            schemas.validate("MinorCreditorAccountHeaderResponse", json.writeValueAsBytes(response));
        } catch (OpalApiException | JacksonException exception) {
            // Stored-data failures are server errors; validation diagnostics can contain personal values.
            throw new IllegalStateException("Invalid Minor Creditor account header");
        }
    }

    public void validate(MinorCreditorAccountAtAGlanceResponse response) {
        try {
            schemas.validate("MinorCreditorAccountAtAGlanceResponse", json.writeValueAsBytes(response));
        } catch (OpalApiException | JacksonException exception) {
            // Stored-data/serialization diagnostics may contain personal values; expose only the safe operation label.
            throw new IllegalStateException("Invalid Minor Creditor account summary");
        }
    }
}
