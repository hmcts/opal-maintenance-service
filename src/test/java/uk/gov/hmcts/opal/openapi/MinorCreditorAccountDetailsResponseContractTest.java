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

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorCreditorAccountDetailsResponseContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PARTY = "/minor_creditor_account_party";
    private static final String BANK = PARTY + "/bank_account_details";
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsIndividualOrganisationAndWithheldBanking() throws IOException {
        var value = details();
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();

        var party = (ObjectNode) value.at(PARTY + "/party_details");
        party.put("organisation", true);
        party.remove("individual_details");
        party.putObject("organisation_details").put("organisation_name", "Meridian Support Foundation");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();

        ((ObjectNode) value.at(BANK)).remove("uk_bank_details");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"UK Bank", "Non-UK Bank", "None or not applicable"})
    void bankTypeRemainsVisibleWhenNestedDetailsAreWithheld(String type) throws IOException {
        var value = details();
        ((ObjectNode) value.at(BANK)).remove("uk_bank_details");
        ((ObjectNode) value.at(BANK)).put("bank_account_type", type);
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @Test
    void acceptsNonUkBankingWithoutOptionalBicAndIban() throws IOException {
        var value = details();
        var bank = (ObjectNode) value.at(BANK);
        bank.put("bank_account_type", "Non-UK Bank");
        bank.remove("uk_bank_details");
        bank.putObject("non_uk_bank_details").put("account_name", "Helen Carter")
            .put("payment_reference", "MAINTENANCE");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/creditor_account_id", "/version_number", PARTY,
        PARTY + "/minor_creditor_party_id", PARTY + "/minor_creditor_party_type", PARTY + "/party_details",
        PARTY + "/party_details/organisation", PARTY + "/party_details/individual_details/forenames",
        PARTY + "/party_details/individual_details/surname", PARTY + "/address_details",
        PARTY + "/address_details/address_line_1", PARTY + "/address_details/country_id",
        PARTY + "/address_details/country_name", BANK, BANK + "/bank_account_type",
        BANK + "/uk_bank_details/account_name", BANK + "/uk_bank_details/sort_code",
        BANK + "/uk_bank_details/account_number", BANK + "/uk_bank_details/payment_reference"})
    void rejectsMissingAndNullRequiredValues(String path) throws IOException {
        int separator = path.lastIndexOf('/');
        var missing = details();
        ((ObjectNode) missing.at(path.substring(0, separator))).remove(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(missing)).isInstanceOf(OpalApiException.class);
        var explicitNull = details();
        ((ObjectNode) explicitNull.at(path.substring(0, separator))).putNull(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(explicitNull)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/creditor_account_id", "/version_number", PARTY + "/minor_creditor_party_id",
        PARTY + "/address_details/country_id"})
    void rejectsNumericIdsAndVersions(String path) throws IOException {
        var value = details();
        int separator = path.lastIndexOf('/');
        ((ObjectNode) value.at(path.substring(0, separator))).put(path.substring(separator + 1), 9007199254742993L);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"date_of_birth", "aliases", "restrict_personal_information", "contact_details",
        "employment_details", "foreign_authority_reference", "party_id"})
    void rejectsFieldsOutsideTheNamesOnlyPartyProjection(String field) throws IOException {
        var value = details();
        ((ObjectNode) value.at(PARTY + "/party_details")).put(field, "SYNTHETIC_EXCLUDED");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"both-names", "neither-name", "wrong-flag", "wrong-bank", "both-banks", "none-with-bank"})
    void rejectsInconsistentNameAndBankBranches(String scenario) throws IOException {
        var value = details();
        var party = (ObjectNode) value.at(PARTY + "/party_details");
        var bank = (ObjectNode) value.at(BANK);
        switch (scenario) {
            case "both-names" -> party.putObject("organisation_details").put("organisation_name", "Meridian");
            case "neither-name" -> party.remove("individual_details");
            case "wrong-flag" -> party.put("organisation", true);
            case "wrong-bank" -> bank.put("bank_account_type", "Non-UK Bank");
            case "both-banks" -> bank.putObject("non_uk_bank_details").put("account_name", "Helen Carter")
                .put("payment_reference", "MAINTENANCE");
            case "none-with-bank" -> bank.put("bank_account_type", "None or not applicable");
            default -> throw new IllegalArgumentException(scenario);
        }
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    private static ObjectNode details() throws IOException {
        try (var input = MinorCreditorAccountDetailsResponseContractTest.class.getResourceAsStream(
            "/account-details/minor-creditor-details.json")) {
            return (ObjectNode) JSON.readTree(input);
        }
    }

    private static void validate(ObjectNode value) {
        validator.validate("MinorCreditorAccountDetailsResponse", JSON.writeValueAsBytes(value));
    }
}
