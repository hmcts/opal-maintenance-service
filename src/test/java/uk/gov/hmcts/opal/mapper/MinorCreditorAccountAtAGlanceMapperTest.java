package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountAtAGlanceProjection;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorCreditorAccountAtAGlanceMapperTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;
    private final MinorCreditorAccountAtAGlanceMapper mapper =
        Mappers.getMapper(MinorCreditorAccountAtAGlanceMapper.class);

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void mapsTheCompleteIndividualRepresentation() throws IOException {
        try (var input = getClass().getResourceAsStream("/account-details/minor-creditor-at-a-glance.json")) {
            assertThat(mapped(values())).isEqualTo(JSON.readTree(input));
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void preservesTheRespondentRestrictionFlag(boolean restricted) {
        var values = values();
        values.put("respondentRestrictPersonalInformation", restricted);
        var tree = mapped(values);

        assertThat(tree.at("/respondent_individual_details").has("restrict_personal_information")).isTrue();
        assertThat(tree.at("/respondent_individual_details/restrict_personal_information").asBoolean())
            .isEqualTo(restricted);
    }

    @Test
    void omitsTheWholeUnlinkedRespondentGroup() {
        var values = values();
        values.keySet().removeIf(key -> key.startsWith("respondent"));
        var tree = mapped(values);

        assertThat(tree.has("respondent_account_id")).isFalse();
        assertThat(tree.has("respondent_account_number")).isFalse();
        assertThat(tree.has("respondent_individual_details")).isFalse();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(booleans = {false, true})
    void mapsBacsOnlyForStoredTrue(Boolean payByBacs) {
        var values = values();
        values.put("payByBacs", payByBacs);
        var tree = mapped(values);

        assertThat(tree.at("/payout_status/payment_method").asString())
            .isEqualTo(Boolean.TRUE.equals(payByBacs) ? "BACS payments" : "Cheque payments");
        assertThat(tree.at("/payout_status/payment_hold").asBoolean()).isFalse();
    }

    @Test
    void mapsOnlyTheOrganisationNameAndKeepsTheInternationalAddress() {
        var values = values();
        values.put("organisation", true);
        values.put("organisationName", "Meridian Support Foundation");
        values.put("addressLine1", "24 rue des Lilas");
        values.put("countryName", "France");
        var tree = mapped(values);

        assertThat(tree.at("/party_details/organisation").asBoolean()).isTrue();
        assertThat(tree.at("/party_details/organisation_details/organisation_name").asString())
            .isEqualTo("Meridian Support Foundation");
        assertThat(tree.get("party_details").has("individual_details")).isFalse();
        assertThat(tree.at("/address_details/address_line_1").asString()).isEqualTo("24 rue des Lilas");
        assertThat(tree.at("/address_details/country_name").asString()).isEqualTo("France");
    }

    @Test
    void nullOrganisationUsesTheEstablishedIndividualFallback() {
        var values = values();
        values.put("organisation", null);

        assertThat(mapped(values).at("/party_details/organisation").asBoolean()).isFalse();
    }

    @Test
    void omitsOptionalTitlesAndAddressValues() {
        var values = values();
        values.remove("title");
        values.remove("respondentTitle");
        values.remove("addressLine2");
        values.remove("postcode");
        var tree = mapped(values);

        assertThat(tree.at("/party_details/individual_details").has("title")).isFalse();
        assertThat(tree.get("respondent_individual_details").has("title")).isFalse();
        assertThat(tree.get("address_details").has("address_line_2")).isFalse();
        assertThat(tree.get("address_details").has("postcode")).isFalse();
    }

    @Test
    void preservesDistinctBigintIdentifiersAndVersionAsExactStrings() {
        var values = values();
        values.put("creditorAccountId", 9007199254742993L);
        values.put("partyId", 9007199254742995L);
        values.put("versionNumber", 9007199254742997L);
        values.put("countryId", 9007199254742999L);
        values.put("respondentAccountId", 9007199254743001L);
        var tree = mapped(values);

        assertThat(tree.get("creditor_account_id").asString()).isEqualTo("9007199254742993");
        assertThat(tree.at("/party_details/party_id").asString()).isEqualTo("9007199254742995");
        assertThat(tree.get("version_number").asString()).isEqualTo("9007199254742997");
        assertThat(tree.at("/address_details/country_id").asString()).isEqualTo("9007199254742999");
        assertThat(tree.get("respondent_account_id").asString()).isEqualTo("9007199254743001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"respondentForenames", "respondentSurname", "respondentRestrictPersonalInformation"})
    void presentIncompleteRespondentFailsSchemaValidationInsteadOfDisappearing(String missing) {
        var values = values();
        values.remove(missing);
        var response = mapper.toResponse(projection(values));

        assertThat(response.getRespondentIndividualDetails()).isNotNull();
        assertThatThrownBy(() -> validator.validate("MinorCreditorAccountAtAGlanceResponse",
            JSON.writeValueAsBytes(response))).isInstanceOf(OpalApiException.class);
    }

    private JsonNode mapped(Map<String, Object> values) {
        var tree = JSON.valueToTree(mapper.toResponse(projection(values)));
        validator.validate("MinorCreditorAccountAtAGlanceResponse", JSON.writeValueAsBytes(tree));
        return tree;
    }

    private static MinorCreditorAccountAtAGlanceProjection projection(Map<String, Object> values) {
        return new SpelAwareProxyProjectionFactory().createProjection(
            MinorCreditorAccountAtAGlanceProjection.class, values);
    }

    private static Map<String, Object> values() {
        var values = new HashMap<String, Object>();
        values.put("creditorAccountId", 940101L);
        values.put("versionNumber", 7L);
        values.put("partyId", 940111L);
        values.put("organisation", false);
        values.put("title", "Mrs");
        values.put("forenames", "Helen");
        values.put("surname", "Carter");
        values.put("addressLine1", "12 Orchard Way");
        values.put("addressLine2", "Cambridge");
        values.put("postcode", "CB2 1AB");
        values.put("countryId", 1L);
        values.put("countryName", "United Kingdom");
        values.put("payByBacs", true);
        values.put("respondentAccountId", 930101L);
        values.put("respondentAccountNumber", "26000101A");
        values.put("respondentPartyId", 930111L);
        values.put("respondentTitle", "Mr");
        values.put("respondentForenames", "Daniel");
        values.put("respondentSurname", "Hayes");
        values.put("respondentRestrictPersonalInformation", false);
        return values;
    }
}
