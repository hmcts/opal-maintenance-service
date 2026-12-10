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
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorCreditorAccountHeaderResponseContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsIndividualAndOrganisationHeaders() {
        assertThatCode(() -> validate(individualHeader())).doesNotThrowAnyException();
        var organisation = individualHeader();
        var party = (ObjectNode) organisation.get("party_details");
        party.put("organisation", true);
        party.remove("individual_details");
        party.putObject("organisation_details").put("organisation_name", "Meridian Support Foundation");

        assertThatCode(() -> validate(organisation)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/creditor_account_id", "/account_number", "/account_type", "/version_number",
        "/business_unit", "/business_unit/business_unit_id", "/business_unit/business_unit_code",
        "/business_unit/business_unit_name", "/party_details", "/party_details/party_id",
        "/party_details/organisation", "/party_details/individual_details",
        "/party_details/individual_details/forenames", "/party_details/individual_details/surname",
        "/awaiting_payout", "/payment_hold"})
    void rejectsMissingAndNullRequiredValues(String path) {
        int separator = path.lastIndexOf('/');
        var missing = individualHeader();
        ((ObjectNode) missing.at(path.substring(0, separator))).remove(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(missing)).isInstanceOf(OpalApiException.class);
        var explicitNull = individualHeader();
        ((ObjectNode) explicitNull.at(path.substring(0, separator))).putNull(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(explicitNull)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"creditor_account_id", "version_number"})
    void rejectsNumericRootIdentifiers(String property) {
        assertThatThrownBy(() -> validate(individualHeader().put(property, 9007199254742993L)))
            .isInstanceOf(OpalApiException.class);
    }

    @Test
    void rejectsNumericPartyIdentifier() {
        var value = individualHeader();
        ((ObjectNode) value.get("party_details")).put("party_id", 9007199254742995L);

        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "0.01", "125.35", "9999999999.99"})
    void acceptsNonnegativeDecimalMoney(String amount) {
        assertThatCode(() -> validate(individualHeader().put("awaiting_payout", new BigDecimal(amount))))
            .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "125.351"})
    void rejectsInvalidPayoutWithoutRounding(String amount) {
        assertThatThrownBy(() -> validate(individualHeader().put("awaiting_payout", new BigDecimal(amount))))
            .isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"both", "neither", "wrong-flag", "missing-organisation-name"})
    void enforcesTheMatchingNameBranch(String scenario) {
        var value = individualHeader();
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

    @ParameterizedTest
    @ValueSource(strings = {"address", "contact_details", "date_of_birth", "bank_details",
        "restrict_personal_information", "restriction_reason", "aliases"})
    void rejectsDetailsOutsideTheNameOnlyContract(String property) {
        var value = individualHeader();
        ((ObjectNode) value.at("/party_details/individual_details")).put(property, "synthetic-private-value");

        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void rejectsAnotherEndpointAccountLabel() {
        assertThatThrownBy(() -> validate(individualHeader().put("account_type", "Applicant")))
            .isInstanceOf(OpalApiException.class);
    }

    private static ObjectNode individualHeader() {
        return (ObjectNode) JSON.readTree("""
            {"creditor_account_id":"940001","account_number":"26000001D",
             "account_type":"Minor creditor","version_number":"7",
             "business_unit":{"business_unit_id":31004,"business_unit_code":"MC01",
                              "business_unit_name":"Example Minor Creditor Unit"},
             "party_details":{"party_id":"940011","organisation":false,
                              "individual_details":{"forenames":"Sarah","surname":"Walker"}},
             "awaiting_payout":125.35,"payment_hold":false}
            """);
    }

    private static void validate(ObjectNode value) {
        validator.validate("MinorCreditorAccountHeaderResponse", JSON.writeValueAsBytes(value));
    }
}
