package uk.gov.hmcts.opal.mapper;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.dto.ApplicantAccountEdit;
import uk.gov.hmcts.opal.exception.RequestValidationError;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountUpdateRequest;

@Component
@RequiredArgsConstructor
public class ApplicantAccountUpdateMapper {
    private final JsonMapper json;

    public ApplicantAccountEdit toEdit(ApplicantAccountUpdateRequest request) {
        if (request == null || request.getApplicantDetails() == null) {
            throw invalid();
        }
        try {
            return json.readValue(json.writeValueAsBytes(request.getApplicantDetails()), ApplicantAccountEdit.class);
        } catch (RuntimeException exception) {
            // Binding diagnostics may include submitted personal values.
            throw invalid();
        }
    }

    private static OpalApiException invalid() {
        return new OpalApiException(RequestValidationError.INVALID_REQUEST, "Invalid Applicant amendment form");
    }
}
