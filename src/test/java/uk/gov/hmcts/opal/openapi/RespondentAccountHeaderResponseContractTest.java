package uk.gov.hmcts.opal.openapi;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountHeaderResponseContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsCompleteHeaderAndExplicitNullCaseType() {
        assertThatCode(() -> validate(validHeaderJson())).doesNotThrowAnyException();
        assertThatCode(() -> validate(validHeaderJson().putNull("case_type"))).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"respondent_account_id", "respondent_account_party_id", "party_id", "version_number"})
    void rejectsNumericBigintIdsAndVersion(String field) {
        var value = validHeaderJson().put(field, 9007199254740993L);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/respondent_account_id", "/respondent_account_party_id", "/party_id", "/account_number",
        "/account_type", "/business_unit", "/business_unit/business_unit_id", "/business_unit/business_unit_code",
        "/business_unit/business_unit_name", "/account_status_reference",
        "/account_status_reference/account_status_code", "/account_status_reference/account_status_display_name",
        "/individual_details", "/individual_details/forenames", "/individual_details/surname",
        "/payment_state_summary", "/payment_state_summary/balance", "/payment_state_summary/arrears",
        "/payment_state_summary/date_arrears_last_updated", "/version_number", "/has_outstanding_case_hearing"})
    void rejectsMissingOrInvalidHeaderFields(String path) {
        int separator = path.lastIndexOf('/');
        var missing = validHeaderJson();
        ((ObjectNode) missing.at(path.substring(0, separator))).remove(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(missing)).as("missing %s", path).isInstanceOf(OpalApiException.class);
        var explicitNull = validHeaderJson();
        ((ObjectNode) explicitNull.at(path.substring(0, separator))).putNull(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(explicitNull)).as("null %s", path).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"case_type", "enforcement_status_summary"})
    void requiresNullableFieldsToBePresent(String field) {
        var value = validHeaderJson();
        value.remove(field);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"date_of_birth", "age", "restrict_personal_information", "address", "contact_details"})
    void rejectsAdditionalIndividualDetails(String field) {
        var value = validHeaderJson();
        ((ObjectNode) value.get("individual_details")).put(field, "synthetic-extra-value");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"enforcement", "hearing", "status", "case-type", "date"})
    void rejectsValuesOutsideTheHeaderContract(String scenario) {
        var value = validHeaderJson();
        switch (scenario) {
            case "enforcement" -> value.putObject("enforcement_status_summary");
            case "hearing" -> value.put("has_outstanding_case_hearing", true);
            case "status" -> ((ObjectNode) value.get("account_status_reference")).put("account_status_code", "X");
            case "case-type" -> value.put("case_type", "Unknown");
            case "date" -> ((ObjectNode) value.get("payment_state_summary"))
                .put("date_arrears_last_updated", "2026-02-28T23:59:58");
            default -> throw new IllegalArgumentException("Unexpected test scenario");
        }
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    private static ObjectNode validHeaderJson() {
        return (ObjectNode) JSON.readTree("""
            {
              "respondent_account_id": "900001", "respondent_account_party_id": "900101", "party_id": "900011",
              "account_number": "SYNTHETIC-RESPONDENT", "account_type": "Respondent",
              "business_unit": {
                "business_unit_id": 31001, "business_unit_code": "SYN1", "business_unit_name": "Synthetic Header BU"
              },
              "case_type": "REMO In",
              "account_status_reference": {"account_status_code": "L", "account_status_display_name": "Live"},
              "individual_details": {"forenames": "Synthetic", "surname": "Respondent"},
              "payment_state_summary": {
                "balance": 123.45, "arrears": 67.89, "date_arrears_last_updated": "2026-02-28"
              },
              "version_number": "7", "enforcement_status_summary": null, "has_outstanding_case_hearing": false
            }
            """);
    }

    private static void validate(ObjectNode value) {
        validator.validate("RespondentAccountHeaderResponse", value.toString().getBytes(StandardCharsets.UTF_8));
    }
}
