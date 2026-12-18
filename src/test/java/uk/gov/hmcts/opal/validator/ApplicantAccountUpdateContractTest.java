package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountUpdateContractTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadContract() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsCompleteFormAndOptionalNullRemovals() {
        var body = form();
        ((ObjectNode) body.path("applicantDetails")).putNull("contact_details").putNull("third_party_details");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void acceptsSurnameOnlyApplicant(boolean explicitNull) {
        var body = form();
        var individual = (ObjectNode) body.path("applicantDetails").path("party_details").path("individual_details");
        if (explicitNull) {
            individual.putNull("forenames");
        } else {
            individual.remove("forenames");
        }
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"omitted", "null", "empty"})
    void rejectsMissingNullOrEmptySurname(String value) {
        var body = form();
        var individual = (ObjectNode) body.path("applicantDetails").path("party_details").path("individual_details");
        switch (value) {
            case "omitted" -> individual.remove("surname");
            case "null" -> individual.putNull("surname");
            default -> individual.put("surname", "");
        }
        assertThatThrownBy(() -> validate(body)).isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"party_id", "applicant_account_id", "applicant_account_number", "pay_by_bacs", "version"})
    void rejectsServerOwnedInput(String field) {
        var body = form();
        ((ObjectNode) body.path("applicantDetails")).put(field, "1");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void rejectsMissingAddress() {
        var body = form();
        ((ObjectNode) body.path("applicantDetails")).remove("address");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(RuntimeException.class);
    }

    private static ObjectNode form() {
        return (ObjectNode) JSON.readTree("""
            {"applicantDetails":{"party_details":{"organisation":false,"individual_details":{
            "forenames":"Synthetic","surname":"Applicant","aliases":null}},
            "address":{"address_line_1":"Synthetic address","country":"1"}}}
            """);
    }

    private static void validate(ObjectNode body) {
        validator.validate("ApplicantAccountUpdateRequest", JSON.writeValueAsBytes(body));
    }
}
