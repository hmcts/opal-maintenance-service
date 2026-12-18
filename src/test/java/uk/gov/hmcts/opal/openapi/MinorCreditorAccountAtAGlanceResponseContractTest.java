package uk.gov.hmcts.opal.openapi;

import jakarta.validation.Validation;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorCreditorAccountAtAGlanceResponseContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsLinkedAndUnlinkedSummaries() throws IOException {
        assertThatCode(() -> validate(summary())).doesNotThrowAnyException();
        var unlinked = summary();
        unlinked.remove("respondent_account_id");
        unlinked.remove("respondent_account_number");
        unlinked.remove("respondent_individual_details");

        assertThatCode(() -> validate(unlinked)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void preservesBothRestrictionFlagValues(boolean restricted) throws IOException {
        var value = summary();
        ((ObjectNode) value.get("respondent_individual_details")).put("restrict_personal_information", restricted);

        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/creditor_account_id", "/version_number", "/party_details", "/party_details/party_id",
        "/party_details/organisation", "/party_details/individual_details",
        "/party_details/individual_details/forenames", "/party_details/individual_details/surname",
        "/address_details", "/address_details/address_line_1", "/address_details/country_id",
        "/address_details/country_name", "/payout_status", "/payout_status/payment_method",
        "/payout_status/payment_hold", "/respondent_account_id", "/respondent_account_number",
        "/respondent_individual_details", "/respondent_individual_details/forenames",
        "/respondent_individual_details/surname", "/respondent_individual_details/restrict_personal_information"})
    void rejectsMissingAndNullRequiredValuesOrPartialRespondentGroups(String path) throws IOException {
        int separator = path.lastIndexOf('/');
        var missing = summary();
        ((ObjectNode) missing.at(path.substring(0, separator))).remove(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(missing)).isInstanceOf(OpalApiException.class);
        var explicitNull = summary();
        ((ObjectNode) explicitNull.at(path.substring(0, separator))).putNull(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(explicitNull)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/creditor_account_id", "/version_number", "/party_details/party_id",
        "/address_details/country_id", "/respondent_account_id"})
    void rejectsNumericIdentifiers(String path) throws IOException {
        var value = summary();
        int separator = path.lastIndexOf('/');
        ((ObjectNode) value.at(path.substring(0, separator))).put(path.substring(separator + 1), 9007199254742993L);

        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"both", "neither", "wrong-flag", "missing-organisation-name"})
    void enforcesTheMatchingNameBranch(String scenario) throws IOException {
        var value = summary();
        var party = (ObjectNode) value.get("party_details");
        switch (scenario) {
            case "both" -> party.putObject("organisation_details").put("organisation_name", "Meridian Foundation");
            case "neither" -> party.remove("individual_details");
            case "wrong-flag" -> party.put("organisation", true);
            case "missing-organisation-name" -> {
                party.put("organisation", true);
                party.remove("individual_details");
                party.putObject("organisation_details");
            }
            default -> throw new IllegalArgumentException("Unexpected test scenario");
        }

        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void acceptsAnOrganisationSummary() throws IOException {
        var value = summary();
        var party = (ObjectNode) value.get("party_details");
        party.put("organisation", true);
        party.remove("individual_details");
        party.putObject("organisation_details").put("organisation_name", "Meridian Support Foundation");

        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"restriction_reason", "bank_details", "contact_details", "date_of_birth", "aliases"})
    void rejectsExcludedRespondentFields(String property) throws IOException {
        var value = summary();
        ((ObjectNode) value.get("respondent_individual_details")).put(property, "synthetic-private-value");

        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void excludesMinorCreditorRestrictionFields() throws IOException {
        var value = summary();
        ((ObjectNode) value.at("/party_details/individual_details")).put("restrict_personal_information", true);

        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void enforcesFixedHoldAndPaymentLabels() throws IOException {
        var hold = summary();
        ((ObjectNode) hold.get("payout_status")).put("payment_hold", true);
        assertThatThrownBy(() -> validate(hold)).isInstanceOf(OpalApiException.class);
        var label = summary();
        ((ObjectNode) label.get("payout_status")).put("payment_method", "Cash payments");
        assertThatThrownBy(() -> validate(label)).isInstanceOf(OpalApiException.class);
        ((ObjectNode) label.get("payout_status")).put("payment_method", "Cheque payments");
        assertThatCode(() -> validate(label)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"AtAGlancePartyDetails:Organisation", "AtAGlancePayoutStatus:PaymentHold",
        "AtAGlanceRespondentIndividual:RestrictPersonalInformation"})
    void generatedBooleanAccessorsKeepRequiredValueValidation(String descriptor) throws Exception {
        var parts = descriptor.split(":");
        var type = Class.forName("uk.gov.hmcts.opal.generated.model.MinorCreditorAccount" + parts[0]);
        assertThat(type.getMethod("is" + parts[1]).getReturnType()).isEqualTo(Boolean.class);
        var empty = type.getConstructor().newInstance();
        String property = Character.toLowerCase(parts[1].charAt(0)) + parts[1].substring(1);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(empty))
                .anyMatch(violation -> violation.getPropertyPath().toString().equals(property));
        }
    }

    private static ObjectNode summary() throws IOException {
        try (var input = MinorCreditorAccountAtAGlanceResponseContractTest.class.getResourceAsStream(
            "/account-details/minor-creditor-at-a-glance.json")) {
            return (ObjectNode) JSON.readTree(input);
        }
    }

    private static void validate(ObjectNode value) {
        validator.validate("MinorCreditorAccountAtAGlanceResponse", JSON.writeValueAsBytes(value));
    }
}
