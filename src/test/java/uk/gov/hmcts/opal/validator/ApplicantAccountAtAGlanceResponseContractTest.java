package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountAtAGlanceResponseContractTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadContract() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsApprovedIndividualSummary() {
        assertThatCode(() -> validate(summary())).doesNotThrowAnyException();
    }

    @Test
    void rejectsNumericIdentifiersAndExcludedFields() {
        ObjectNode numeric = summary();
        numeric.put("respondent_account_id", 1);
        assertThatThrownBy(() -> validate(numeric)).isInstanceOf(RuntimeException.class);
        ObjectNode value = summary();
        ((ObjectNode) value.get("applicant_account_party")).putObject("contact_details");
        ObjectNode excluded = value;
        assertThatThrownBy(() -> validate(excluded)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void payoutIsRequiredOnlyForCreditor() {
        ObjectNode value = summary();
        value.put("is_creditor", false);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
        value.remove("payout_status");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
        value.put("is_creditor", true);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    private static ObjectNode summary() {
        return (ObjectNode) JSON.readTree("""
            {"respondent_account_id":"101","respondent_account_number":"SYNTH-R",
             "applicant_account_party":{"applicant_account_party_id":"2","applicant_account_id":"3",
             "party_id":"4","applicant_account_number":"SYNTH-A","applicant_party_type":"Applicant",
             "party_details":{"party_id":"4","organisation":false,
             "individual_details":{"forenames":"Synthetic","surname":"Applicant"}},
             "address":{"address_line_1":"Synthetic address","country":"1"}},
             "respondent_individual_details":{"forenames":"Synthetic","surname":"Respondent"},
             "is_creditor":true,"payout_status":{"payment_method":"BACS payments","payment_hold":false}}
            """);
    }

    private static void validate(ObjectNode value) {
        validator.validate("ApplicantAccountAtAGlanceGetResponse", JSON.writeValueAsBytes(value));
    }
}
