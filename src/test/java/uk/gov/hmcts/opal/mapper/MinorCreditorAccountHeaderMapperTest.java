package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountHeaderProjection;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorCreditorAccountHeaderMapperTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;
    private final MinorCreditorAccountHeaderMapper mapper = Mappers.getMapper(MinorCreditorAccountHeaderMapper.class);

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void mapsIndividualIdentityPayoutAndHoldWithoutExtraPartyData() {
        var tree = mapped(values());
        assertThat(tree.get("creditor_account_id").asString()).isEqualTo("940001");
        assertThat(tree.get("account_number").asString()).isEqualTo("26000001D");
        assertThat(tree.get("account_type").asString()).isEqualTo("Minor creditor");
        assertThat(tree.get("version_number").asString()).isEqualTo("7");
        assertThat(tree.at("/business_unit/business_unit_id").asInt()).isEqualTo(31004);
        assertThat(tree.at("/business_unit/business_unit_code").asString()).isEqualTo("MC01");
        assertThat(tree.at("/business_unit/business_unit_name").asString()).isEqualTo("Example Minor Creditor Unit");
        assertThat(tree.at("/party_details/party_id").asString()).isEqualTo("940011");
        assertThat(tree.at("/party_details/organisation").asBoolean()).isFalse();
        assertThat(tree.at("/party_details/individual_details/forenames").asString()).isEqualTo("Sarah");
        assertThat(tree.at("/party_details/individual_details/surname").asString()).isEqualTo("Walker");
        assertThat(tree.at("/party_details/individual_details").size()).isEqualTo(2);
        assertThat(tree.get("party_details").has("organisation_details")).isFalse();
        assertThat(new BigDecimal(tree.get("awaiting_payout").toString())).isEqualByComparingTo("125.35");
        assertThat(tree.get("payment_hold").asBoolean()).isFalse();
    }

    @Test
    void mapsOnlyTheOrganisationNameBranch() {
        var row = values();
        row.put("organisation", true);
        row.put("organisationName", "Meridian Support Foundation");
        row.put("paymentHold", true);
        var tree = mapped(row);
        assertThat(tree.at("/party_details/organisation").asBoolean()).isTrue();
        assertThat(tree.at("/party_details/organisation_details/organisation_name").asString())
            .isEqualTo("Meridian Support Foundation");
        assertThat(tree.get("party_details").has("individual_details")).isFalse();
        assertThat(tree.get("payment_hold").asBoolean()).isTrue();
    }

    @Test
    void treatsNullOrganisationAsIndividualAndIncludesAnAvailableTitle() {
        var row = values();
        row.put("organisation", null);
        row.put("title", "Ms");
        var tree = mapped(row);
        assertThat(tree.at("/party_details/organisation").asBoolean()).isFalse();
        assertThat(tree.at("/party_details/individual_details/title").asString()).isEqualTo("Ms");
        assertThat(tree.get("party_details").has("organisation_details")).isFalse();
    }

    @Test
    void preservesDistinctBigintIdsAndVersionBeyondBrowserNumericPrecision() {
        var row = values();
        row.put("creditorAccountId", 9007199254742993L);
        row.put("partyId", 9007199254742995L);
        row.put("versionNumber", 9007199254742997L);
        var tree = mapped(row);
        assertThat(tree.get("creditor_account_id").asString()).isEqualTo("9007199254742993");
        assertThat(tree.at("/party_details/party_id").asString()).isEqualTo("9007199254742995");
        assertThat(tree.get("version_number").asString()).isEqualTo("9007199254742997");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0.00", "0.01", "125.35", "9999999999.99"})
    void preservesStoredDecimalAmounts(String amount) {
        var row = values();
        row.put("awaitingPayout", new BigDecimal(amount));
        assertThat(new BigDecimal(mapped(row).get("awaiting_payout").toString())).isEqualByComparingTo(amount);
    }

    @Test
    void leavesInvalidPrecisionForSchemaValidationRatherThanRoundingIt() {
        var row = values();
        row.put("awaitingPayout", new BigDecimal("125.351"));
        var response = mapper.toResponse(projection(row));
        assertThat(response.getAwaitingPayout()).isEqualByComparingTo("125.351");
        assertThatThrownBy(() -> validator.validate("MinorCreditorAccountHeaderResponse",
            JSON.writeValueAsBytes(response))).isInstanceOf(OpalApiException.class);
    }

    private JsonNode mapped(Map<String, Object> values) {
        var response = mapper.toResponse(projection(values));
        var tree = JSON.valueToTree(response);
        validator.validate("MinorCreditorAccountHeaderResponse", JSON.writeValueAsBytes(tree));
        return tree;
    }

    private static MinorCreditorAccountHeaderProjection projection(Map<String, Object> values) {
        return new SpelAwareProxyProjectionFactory().createProjection(
            MinorCreditorAccountHeaderProjection.class, values);
    }

    private static Map<String, Object> values() {
        var values = new HashMap<String, Object>();
        values.put("creditorAccountId", 940001L);
        values.put("partyId", 940011L);
        values.put("versionNumber", 7L);
        values.put("businessUnitId", (short) 31004);
        values.put("businessUnitCode", "MC01");
        values.put("businessUnitName", "Example Minor Creditor Unit");
        values.put("accountNumber", "26000001D");
        values.put("organisation", false);
        values.put("forenames", "Sarah");
        values.put("surname", "Walker");
        values.put("awaitingPayout", new BigDecimal("125.35"));
        values.put("paymentHold", false);
        return values;
    }
}
