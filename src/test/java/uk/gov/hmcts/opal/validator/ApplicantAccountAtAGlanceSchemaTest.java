package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountAtAGlanceSchemaTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator schemas;

    @BeforeAll
    static void loadSchema() throws Exception {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsIndividualSummary() {
        assertThatCode(() -> validate(valid())).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"applicant", "respondent", "both"})
    void acceptsPublishedIndividualsWithoutForenames(String missingForenames) {
        var body = valid();
        if (!"respondent".equals(missingForenames)) {
            ((ObjectNode) body.at("/applicant_account_party/party_details/individual_details")).remove("forenames");
        }
        if (!"applicant".equals(missingForenames)) {
            ((ObjectNode) body.path("respondent_individual_details")).remove("forenames");
        }
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/applicant_account_party/party_details/individual_details",
        "/respondent_individual_details"})
    void stillRequiresSurnameAndRestrictionFlagForBothIndividuals(String path) {
        var body = valid();
        var individual = (ObjectNode) body.at(path);
        individual.remove("surname");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
        individual.put("surname", "Synthetic");
        individual.remove("restrict_personal_information");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"respondent_account_id", "respondent_account_number", "applicant_account_party",
        "respondent_individual_details", "is_creditor", "version"})
    void requiresRootReferencesAndVersion(String field) {
        var body = valid();
        body.remove(field);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void enforcesCreditorPayoutPair() {
        var body = valid();
        body.put("is_creditor", false);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
        body.remove("payout_status");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        body.put("is_creditor", true);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"contact_details", "aliases", "third_party_details", "bank_account_type",
        "uk_bank_details", "non_uk_bank_details"})
    void rejectsFullDetailProperties(String field) {
        var body = valid();
        ((ObjectNode) body.path("applicant_account_party")).put(field, "SYNTHETIC");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"date_of_birth", "age", "restriction_reason", "contact_details"})
    void restrictsRespondentToFourFields(String field) {
        var body = valid();
        ((ObjectNode) body.path("respondent_individual_details")).put(field, "SYNTHETIC");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void forbidsRealPaymentHold() {
        var body = valid();
        ((ObjectNode) body.path("payout_status")).put("payment_hold", true);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void acceptsNameOnlyOrganisationAndRejectsMixedBranches() {
        var body = valid();
        var details = (ObjectNode) body.at("/applicant_account_party/party_details");
        details.put("organisation", true);
        details.remove("individual_details");
        details.putObject("organisation_details").put("organisation_name", "Synthetic organisation");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        ((ObjectNode) details.path("organisation_details")).put("foreign_authority_reference", "SYNTHETIC");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
        ((ObjectNode) details.path("organisation_details")).remove("foreign_authority_reference");
        details.putObject("individual_details").put("surname", "Synthetic");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void rejectsNumericIdentityAndAgeAndNullRequiredValues() {
        var body = valid();
        body.put("respondent_account_id", 201);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
        body.put("respondent_account_id", "201");
        body.putNull("version");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
        body.put("version", 7);
        var individual = (ObjectNode) body.at("/applicant_account_party/party_details/individual_details");
        individual.put("age", 36);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void rejectsWrongPayoutMethodAndApplicantRestrictionReason() {
        var body = valid();
        ((ObjectNode) body.path("payout_status")).put("payment_method", "BACS");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
        ((ObjectNode) body.path("payout_status")).put("payment_method", "BACS payments");
        ((ObjectNode) body.at("/applicant_account_party/party_details/individual_details"))
            .put("restriction_reason", "SYNTHETIC");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    private static void validate(ObjectNode body) {
        schemas.validate("ApplicantAccountAtAGlanceResponse", JSON.writeValueAsBytes(body));
    }

    private static ObjectNode valid() {
        return (ObjectNode) JSON.readTree("""
            {"respondent_account_id":"201","respondent_account_number":"R201","version":7,
             "is_creditor":true,"payout_status":{"payment_method":"BACS payments","payment_hold":false},
             "respondent_individual_details":{"forenames":"Synthetic","surname":"Respondent",
               "restrict_personal_information":false},
             "applicant_account_party":{"applicant_account_id":"101","applicant_account_party_id":"301",
               "party_id":"401","account_number":"A101","applicant_party_type":"Applicant",
               "address":{"address_line_1":"Synthetic address","country_id":1},
               "party_details":{"organisation":false,"individual_details":{
                 "forenames":"Synthetic","surname":"Applicant","restrict_personal_information":false}}}}
            """);
    }
}
