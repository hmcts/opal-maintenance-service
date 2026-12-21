package uk.gov.hmcts.opal.openapi;

import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateRequest;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorCreditorAccountUpdateRequestContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String GROUP = "/minor_creditor_details";
    private static final String PARTY = GROUP + "/party_details";
    private static final String ADDRESS = GROUP + "/address_details";
    private static final String BANK = GROUP + "/bank_account_details";
    private static OpenApiSchemaValidator schemas;

    @BeforeAll
    static void loadSchema() throws IOException {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @AfterAll
    static void releaseSchema() {
        // The compiled bundle is large; retain it for this class, not the remaining unit-test JVM lifetime.
        schemas = null;
    }

    @Test
    void acceptsCompleteNullClearsAndWithheldBanking() throws IOException {
        var request = request();
        ((ObjectNode) request.at(PARTY + "/individual_details")).putNull("title");
        assertThatCode(() -> validate(request)).doesNotThrowAnyException();
        ((ObjectNode) request.at(GROUP)).remove("bank_account_details");
        assertThatCode(() -> validate(request)).doesNotThrowAnyException();
    }

    @Test
    void acceptsOrganisationWithOnlyItsActiveName() throws IOException {
        var request = request();
        var party = (ObjectNode) request.at(PARTY);
        party.put("organisation", true);
        party.putNull("individual_details");
        party.putObject("organisation_details").put("organisation_name", "Willow Support Trust");
        assertThatCode(() -> validate(request)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {GROUP, GROUP + "/party_id", PARTY, PARTY + "/organisation",
        PARTY + "/individual_details/title", PARTY + "/individual_details/forenames",
        PARTY + "/individual_details/surname", PARTY + "/organisation_details", ADDRESS,
        ADDRESS + "/address_line_1", ADDRESS + "/address_line_2", ADDRESS + "/address_line_3",
        ADDRESS + "/address_line_4", ADDRESS + "/address_line_5", ADDRESS + "/postcode",
        ADDRESS + "/country_id", BANK + "/bank_account_type", BANK + "/uk_bank_details",
        BANK + "/non_uk_bank_details"})
    void rejectsMissingEditableProperties(String path) throws IOException {
        var request = request();
        int separator = path.lastIndexOf('/');
        ((ObjectNode) request.at(path.substring(0, separator))).remove(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(request)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {PARTY + "/individual_details/title", PARTY + "/individual_details/forenames",
        PARTY + "/individual_details/surname", ADDRESS + "/address_line_1", ADDRESS + "/address_line_2",
        ADDRESS + "/address_line_3", ADDRESS + "/address_line_4", ADDRESS + "/address_line_5",
        ADDRESS + "/postcode", ADDRESS + "/country_id"})
    void rejectsEmptyTextValues(String path) throws IOException {
        var request = request();
        int separator = path.lastIndexOf('/');
        ((ObjectNode) request.at(path.substring(0, separator))).put(path.substring(separator + 1), "");
        assertThatThrownBy(() -> validate(request)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"both-names", "wrong-name", "null-bank", "both-banks", "readonly", "extra-group"})
    void rejectsMissingEmptyUnknownOrInactiveValues(String scenario) throws IOException {
        var request = request();
        var party = (ObjectNode) request.at(PARTY);
        switch (scenario) {
            case "both-names" -> party.putObject("organisation_details").put("organisation_name", "Willow Trust");
            case "wrong-name" -> party.put("organisation", true);
            case "null-bank" -> ((ObjectNode) request.at(GROUP)).putNull("bank_account_details");
            case "both-banks" -> ((ObjectNode) request.at(BANK)).putObject("uk_bank_details");
            case "readonly" -> ((ObjectNode) request.at(GROUP)).put("pay_by_bacs", true);
            case "extra-group" -> request.put("account_comment", "Not part of this form");
            default -> throw new IllegalArgumentException(scenario);
        }
        assertThatThrownBy(() -> validate(request)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void acceptsHyphenatedSortCode() throws IOException {
        var request = request();
        var bank = (ObjectNode) request.at(BANK);
        bank.put("bank_account_type", "UK Bank");
        bank.putObject("uk_bank_details").put("account_name", "Sarah Bennett").put("sort_code", "11-22-33")
            .put("account_number", "12345678").put("payment_reference", "MAINTENANCE");
        assertThatCode(() -> validate(request)).doesNotThrowAnyException();
        ((ObjectNode) bank.get("uk_bank_details")).put("sort_code", "112233");
        assertThatCode(() -> validate(request)).doesNotThrowAnyException();
        ((ObjectNode) bank.get("uk_bank_details")).put("sort_code", "1-12233");
        assertThatThrownBy(() -> validate(request)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void acceptsCompleteNonUkBankWithoutBicOrIban() throws IOException {
        var request = request();
        var bank = (ObjectNode) request.at(BANK);
        bank.put("bank_account_type", "Non-UK Bank");
        bank.putObject("non_uk_bank_details").put("account_name", "Sarah Bennett")
            .put("payment_reference", "MAINTENANCE").putNull("bic_or_swift_code").putNull("iban")
            .putNull("bank_name").putNull("branch_code_or_sort_code").putNull("account_number");
        assertThatCode(() -> validate(request)).doesNotThrowAnyException();
        ((ObjectNode) bank.get("non_uk_bank_details")).remove("iban");
        assertThatThrownBy(() -> validate(request)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void schemaAndBeanValidationAgreeOnUnicodeAndFalse() throws IOException {
        var json = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var request = request();
            ((ObjectNode) request.at(PARTY + "/individual_details")).putNull("title");
            var bound = json.readValue(JSON.writeValueAsBytes(request), MinorCreditorAccountUpdateRequest.class);
            assertThat(bound.getMinorCreditorDetails().getPartyDetails().isOrganisation()).isFalse();
            assertThat(bound.getMinorCreditorDetails().getPartyDetails().getIndividualDetails().get()
                .getTitle().get()).isNull();
            assertThat(factory.getValidator().validate(bound)).isEmpty();

            for (int length : new int[] {20, 21}) {
                ((ObjectNode) request.at(PARTY + "/individual_details")).put("title", "😀".repeat(length));
                var candidate = json.readValue(JSON.writeValueAsBytes(request),
                    MinorCreditorAccountUpdateRequest.class);
                assertThat(factory.getValidator().validate(candidate).isEmpty()).isEqualTo(length == 20);
                if (length == 20) {
                    assertThatCode(() -> validate(request)).doesNotThrowAnyException();
                } else {
                    assertThatThrownBy(() -> validate(request)).isInstanceOf(OpalApiException.class);
                }
            }

            bound.getMinorCreditorDetails().getPartyDetails().setOrganisation(null);
            assertThat(factory.getValidator().validate(bound)).isNotEmpty();
        }
    }

    private static ObjectNode request() throws IOException {
        try (var input = MinorCreditorAccountUpdateRequestContractTest.class.getResourceAsStream(
            "/account-details/minor-creditor-update-request.json")) {
            return (ObjectNode) JSON.readTree(input);
        }
    }

    private static void validate(ObjectNode request) {
        schemas.validate("MinorCreditorAccountUpdateRequest", JSON.writeValueAsBytes(request));
    }
}
