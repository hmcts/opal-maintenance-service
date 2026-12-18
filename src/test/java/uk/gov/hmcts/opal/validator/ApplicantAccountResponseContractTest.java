package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountResponseContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadContract() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void generatedContactDetailsRemainValidWhenOnlyOneFieldIsPresent() {
        ObjectNode response = individual();
        ((ObjectNode) response.get("applicant_account_party")).putObject("contact_details")
            .put("main_telephone_number", "SYNTHETIC_MAIN");
        ApplicantAccountGetResponse model = JSON.treeToValue(response, ApplicantAccountGetResponse.class);
        ObjectNode serialized = (ObjectNode) JSON.valueToTree(model);
        assertThatCode(() -> validate(serialized)).doesNotThrowAnyException();
    }

    @Test
    void generatedResponseOmitsWithheldBankingAndInapplicablePartyVariant() {
        ApplicantAccountGetResponse model = JSON.treeToValue(individual(), ApplicantAccountGetResponse.class);
        ObjectNode serialized = (ObjectNode) JSON.valueToTree(model);
        assertThat(serialized.at("/applicant_account_party").has("bank_account_type")).isFalse();
        assertThat(serialized.at("/applicant_account_party/party_details").has("organisation_details")).isFalse();
        assertThatCode(() -> validate(serialized)).doesNotThrowAnyException();
    }

    @Test
    void acceptsFullIndividualAndRejectsNumericRespondentId() {
        ObjectNode response = individual();
        assertThatCode(() -> validate(response)).doesNotThrowAnyException();
        response.put("respondent_account_id", 9000000001L);
        assertThatThrownBy(() -> validate(response)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void bankingIsOptionalButSelectionsAreExclusive() {
        ObjectNode response = individual();
        ObjectNode account = (ObjectNode) response.get("applicant_account_party");
        ObjectNode banking = account.putObject("bank_account_type");
        banking.put("bank_account_type", "None or not applicable");
        assertThatCode(() -> validate(response)).doesNotThrowAnyException();
        banking.putObject("uk_bank_details");
        assertThatThrownBy(() -> validate(response)).isInstanceOf(RuntimeException.class);
    }

    @Test
    void organisationRequiresForeignReferenceAndCannotExposeThirdParty() {
        ObjectNode response = individual();
        ObjectNode account = (ObjectNode) response.get("applicant_account_party");
        ObjectNode party = (ObjectNode) account.get("party_details");
        party.put("organisation", true);
        party.remove("individual_details");
        ObjectNode organisation = party.putObject("organisation_details");
        organisation.put("organisation_name", "Synthetic Organisation");
        assertThatThrownBy(() -> validate(response)).isInstanceOf(RuntimeException.class);
        organisation.put("foreign_authority_reference", "SYNTH");
        assertThatCode(() -> validate(response)).doesNotThrowAnyException();
        account.putObject("third_party_details");
        assertThatThrownBy(() -> validate(response)).isInstanceOf(RuntimeException.class);
    }

    private static ObjectNode individual() {
        return (ObjectNode) JSON.readTree("""
            {"respondent_account_id":"9000000001","applicant_account_party":{
              "applicant_account_party_id":"9000000002","applicant_account_id":"9000000003",
              "party_id":"9000000004","applicant_account_number":"SYNTH",
              "applicant_party_type":"Applicant",
              "party_details":{"party_id":"9000000004","organisation":false,
                "individual_details":{"forenames":"Synthetic","surname":"Applicant"}},
              "address":{"address_line_1":"Synthetic address","country":"1"}}}
            """);
    }

    private static void validate(ObjectNode response) {
        validator.validate("ApplicantAccountGetResponse", JSON.writeValueAsBytes(response));
    }
}
