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

class ApplicantAccountHeaderResponseContractTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadContract() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsIndividualCreditorHeader() {
        assertThatCode(() -> validate(header())).doesNotThrowAnyException();
    }

    @Test
    void acceptsSurnameOnlyIndividualHeader() {
        ObjectNode value = header();
        ((ObjectNode) value.get("party_details").get("individual_details")).remove("forenames");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @Test
    void acceptsOrganisationNonCreditorHeader() {
        ObjectNode value = header();
        value.put("is_creditor", false).remove(java.util.List.of("awaiting_payout", "payment_hold"));
        ObjectNode party = (ObjectNode) value.get("party_details");
        party.put("organisation", true).remove("individual_details");
        party.putObject("organisation_details").put("organisation_name", "Synthetic organisation");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"applicant_account_id", "respondent_account_id", "applicant_account_party_id", "party_id"})
    void rejectsNumericResponseIdentifiers(String field) {
        ObjectNode value = header().put(field, 1);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"applicant_account_id", "respondent_account_id", "applicant_account_party_id", "party_id",
        "applicant_account_number", "business_unit_id", "version", "account_status_reference", "party_details",
        "is_creditor", "has_outstanding_case_hearing", "awaiting_payout", "payment_hold"})
    void rejectsMissingMandatoryFields(String field) {
        ObjectNode value = header();
        value.remove(field);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void requiresExactStatusPair() {
        ObjectNode value = header();
        ObjectNode status = (ObjectNode) value.get("account_status_reference");
        status.put("account_status_code", "C");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
        status.put("account_status_display_name", "Completed");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
        status.put("account_status_code", "X");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void rejectsBothNameBranches() {
        ObjectNode value = header();
        ((ObjectNode) value.get("party_details")).putObject("organisation_details")
            .put("organisation_name", "Synthetic organisation");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"party_id", "address", "contact_details", "bank_account_type", "date_of_birth",
        "restrict_personal_information", "restriction_reason"})
    void rejectsAdditionalPersonalFields(String field) {
        ObjectNode value = header();
        ((ObjectNode) value.get("party_details")).put(field, "Synthetic excluded value");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void forbidsNonCreditorPayoutFieldsIncludingNulls() {
        ObjectNode value = header().put("is_creditor", false);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
        value.remove(java.util.List.of("awaiting_payout", "payment_hold"));
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
        value.putNull("payment_hold");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void rejectsTrueHearing() {
        ObjectNode value = header().put("has_outstanding_case_hearing", true);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "0.001"})
    void rejectsInvalidMoney(String amount) {
        ObjectNode value = header().put("awaiting_payout", new java.math.BigDecimal(amount));
        assertThatThrownBy(() -> validate(value)).isInstanceOf(RuntimeException.class);
    }

    static ObjectNode header() {
        return (ObjectNode) JSON.readTree("""
            {"applicant_account_id":"3","respondent_account_id":"101","applicant_account_party_id":"2",
             "party_id":"4","applicant_account_number":"SYNTH-A","business_unit_id":1,"version":7,
             "account_status_reference":{"account_status_code":"L","account_status_display_name":"Live"},
             "party_details":{"organisation":false,"individual_details":{"forenames":"Synthetic",
             "surname":"Applicant"}},"is_creditor":true,"has_outstanding_case_hearing":false,
             "awaiting_payout":12.75,"payment_hold":true}
            """);
    }

    private static void validate(ObjectNode value) {
        validator.validate("ApplicantAccountHeaderSummaryResponse", JSON.writeValueAsBytes(value));
    }
}
