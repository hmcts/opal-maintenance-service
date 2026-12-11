package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.service.MinorCreditorAccountBankDetailsReader;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountDetailsFixture.projection;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountDetailsFixture.values;

class MinorCreditorAccountDetailsMapperTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator schemas;
    private final MinorCreditorAccountDetailsMapper mapper = Mappers.getMapper(MinorCreditorAccountDetailsMapper.class);
    private final MinorCreditorAccountBankDetailsReader banking = new MinorCreditorAccountBankDetailsReader(JSON);

    @BeforeAll
    static void loadSchema() throws IOException {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void mapsTheCompleteIndividualAndCanonicalBankingIntoTheExpectedJson() throws IOException {
        var value = json(values(), true);
        try (var input = getClass().getResourceAsStream("/account-details/minor-creditor-details.json")) {
            assertThat(value).isEqualTo(JSON.readTree(input));
        }
    }

    @Test
    void mapsOnlyOrganisationNamesAndKeepsTheIndependentBankTypeWhenWithheld() {
        var values = values();
        values.put("organisation", true);
        values.put("organisationName", "Meridian Support Foundation");
        var party = json(values, false).get("minor_creditor_account_party");
        assertThat(party.at("/party_details/organisation").asBoolean()).isTrue();
        assertThat(party.at("/party_details/organisation_details/organisation_name").asString())
            .isEqualTo("Meridian Support Foundation");
        assertThat(party.get("party_details").has("individual_details")).isFalse();
        assertThat(party.at("/bank_account_details/bank_account_type").asString()).isEqualTo("UK Bank");
        assertThat(party.get("bank_account_details").size()).isEqualTo(1);
    }

    @Test
    void mapsNullOrganisationAsIndividualAndPreservesLargeIdsAndZeroVersion() {
        var values = values();
        values.remove("organisation");
        values.put("creditorAccountId", 9007199254742993L);
        values.put("partyId", 9007199254742995L);
        values.put("countryId", 9007199254742997L);
        values.put("versionNumber", 0L);
        var result = json(values, false);
        assertThat(result.get("creditor_account_id").asString()).isEqualTo("9007199254742993");
        assertThat(result.get("version_number").asString()).isEqualTo("0");
        assertThat(result.at("/minor_creditor_account_party/minor_creditor_party_id").asString())
            .isEqualTo("9007199254742995");
        assertThat(result.at("/minor_creditor_account_party/address_details/country_id").asString())
            .isEqualTo("9007199254742997");
        assertThat(result.at("/minor_creditor_account_party/party_details/organisation").asBoolean()).isFalse();
    }

    @Test
    void visiblePartialBankingFailsTheResponseSchemaWhileWithheldBankingDoesNot() {
        var values = values();
        values.remove("bankAccountReference");
        assertThatThrownBy(() -> json(values, true)).isInstanceOf(OpalApiException.class);
        assertThat(json(values, false).at("/minor_creditor_account_party/bank_account_details").size()).isEqualTo(1);
    }

    @Test
    void minimalNonUkBankingOmitsAbsentOptionalFieldsAndPassesTheFinalResponseSchema() {
        var values = values();
        values.put("nonUkBankDetail", """
            {"account_name":"Rachel Collins","payment_reference":"MAINTENANCE"}
            """);
        var bank = json(values, true).at("/minor_creditor_account_party/bank_account_details");
        assertThat(bank.get("bank_account_type").asString()).isEqualTo("Non-UK Bank");
        assertThat(bank.has("uk_bank_details")).isFalse();
        assertThat(bank.get("non_uk_bank_details")).isEqualTo(JSON.readTree("""
            {"account_name":"Rachel Collins","payment_reference":"MAINTENANCE"}
            """));
    }

    private tools.jackson.databind.JsonNode json(Map<String, Object> values, boolean includeBankDetails) {
        var row = projection(values);
        var response = mapper.toResponse(row, banking.read(row, includeBankDetails));
        byte[] body = JSON.writeValueAsBytes(response);
        schemas.validate("MinorCreditorAccountDetailsResponse", body);
        return JSON.readTree(body);
    }
}
