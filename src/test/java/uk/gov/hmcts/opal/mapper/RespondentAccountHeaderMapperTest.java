package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountHeaderProjection;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountHeaderMapperTest {

    private static final JsonMapper JSON = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void mapsStoredHeaderValuesWithoutCalculatingOrRounding() {
        var tree = mapped(headerValues());
        assertThat(tree.get("respondent_account_id").asString()).isEqualTo("900001");
        assertThat(tree.get("respondent_account_party_id").asString()).isEqualTo("900101");
        assertThat(tree.get("party_id").asString()).isEqualTo("900011");
        assertThat(tree.get("account_type").asString()).isEqualTo("Respondent");
        assertThat(tree.get("account_number").asString()).isEqualTo("SYNTHETIC-RESPONDENT");
        assertThat(tree.at("/business_unit/business_unit_id").asInt()).isEqualTo(31001);
        assertThat(tree.at("/business_unit/business_unit_code").asString()).isEqualTo("SYN1");
        assertThat(tree.at("/business_unit/business_unit_name").asString()).isEqualTo("Synthetic Header BU");
        assertThat(new BigDecimal(tree.at("/payment_state_summary/balance").toString()))
            .isEqualByComparingTo("123.45");
        assertThat(new BigDecimal(tree.at("/payment_state_summary/arrears").toString()))
            .isEqualByComparingTo("67.89");
        assertThat(tree.at("/payment_state_summary/date_arrears_last_updated").asString()).isEqualTo("2026-02-28");
        assertThat(tree.get("version_number").asString()).isEqualTo("7");
        assertThat(tree.get("enforcement_status_summary").isNull()).isTrue();
        assertThat(tree.get("has_outstanding_case_hearing").asBoolean()).isFalse();
        assertThat(tree.get("individual_details").size()).isEqualTo(2);
        assertThat(tree.at("/individual_details").has("title")).isFalse();
        assertThat(tree.at("/individual_details/forenames").asString()).isEqualTo("Synthetic");
        assertThat(tree.at("/individual_details/surname").asString()).isEqualTo("Respondent");
    }

    @ParameterizedTest
    @CsvSource({"L,Live", "C,Completed"})
    void mapsStatusCodesToRequiredLabels(String code, String display) {
        var values = headerValues();
        values.put("accountStatus", code);
        values.put("respondentTitle", "Mr");
        var tree = mapped(values);
        assertThat(tree.at("/account_status_reference/account_status_code").asString()).isEqualTo(code);
        assertThat(tree.at("/account_status_reference/account_status_display_name").asString()).isEqualTo(display);
        assertThat(tree.at("/individual_details/title").asString()).isEqualTo("Mr");
    }

    @Test
    void preservesLargeDistinctIdsAndVersion() {
        var values = headerValues();
        values.put("respondentAccountId", 9007199254740993L);
        values.put("respondentAccountPartyId", 9007199254740994L);
        values.put("partyId", 9007199254740995L);
        values.put("versionNumber", 9007199254740996L);
        var tree = mapped(values);
        assertThat(tree.get("respondent_account_id").asString()).isEqualTo("9007199254740993");
        assertThat(tree.get("respondent_account_party_id").asString()).isEqualTo("9007199254740994");
        assertThat(tree.get("party_id").asString()).isEqualTo("9007199254740995");
        assertThat(tree.get("version_number").asString()).isEqualTo("9007199254740996");
    }

    @ParameterizedTest
    @CsvSource({"0.00,-12.34,2024-02-29T23:59:59,2024-02-29", "-123.45,0.00,2026-03-01T00:00:00,2026-03-01"})
    void preservesStoredMoneyAndCalendarDate(String balance, String arrears, String stored, String date) {
        var values = headerValues();
        values.put("accountBalance", new BigDecimal(balance));
        values.put("totalArrears", new BigDecimal(arrears));
        values.put("dateArrearsLastUpdated", LocalDateTime.parse(stored));
        var tree = mapped(values);
        assertThat(new BigDecimal(tree.at("/payment_state_summary/balance").toString())).isEqualByComparingTo(balance);
        assertThat(new BigDecimal(tree.at("/payment_state_summary/arrears").toString())).isEqualByComparingTo(arrears);
        assertThat(tree.at("/payment_state_summary/date_arrears_last_updated").asString()).isEqualTo(date);
    }

    @Test
    void keepsLegacyCaseTypeExplicitlyNull() {
        var values = headerValues();
        values.put("casefileType", null);
        var tree = mapped(values);
        assertThat(tree.has("case_type")).isTrue();
        assertThat(tree.get("case_type").isNull()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"REMO In", "REMO Out", "REMO Out (CMS)"})
    void mapsEveryKnownCaseType(String caseType) {
        var values = headerValues();
        values.put("casefileType", caseType);
        assertThat(mapped(values).get("case_type").asString()).isEqualTo(caseType);
    }

    @ParameterizedTest
    @ValueSource(strings = {"status", "case-type"})
    void failsSafelyForUnknownStoredCodes(String field) {
        var values = headerValues();
        values.put(field.equals("status") ? "accountStatus" : "casefileType", "SYNTHETIC_PRIVATE_VALUE");
        assertThatThrownBy(() -> new RespondentAccountHeaderMapperImpl().toResponse(projection(values)))
            .isInstanceOf(IllegalStateException.class).hasMessageNotContaining("SYNTHETIC_PRIVATE_VALUE");
    }

    private static JsonNode mapped(Map<String, Object> values) {
        var response = new RespondentAccountHeaderMapperImpl().toResponse(projection(values));
        var tree = JSON.valueToTree(response);
        validator.validate("RespondentAccountHeaderResponse", tree.toString().getBytes(StandardCharsets.UTF_8));
        return tree;
    }

    private static RespondentAccountHeaderProjection projection(Map<String, Object> values) {
        return new SpelAwareProxyProjectionFactory().createProjection(RespondentAccountHeaderProjection.class, values);
    }

    private static Map<String, Object> headerValues() {
        var values = new HashMap<String, Object>();
        values.put("respondentAccountId", 900001L);
        values.put("respondentAccountPartyId", 900101L);
        values.put("partyId", 900011L);
        values.put("businessUnitId", (short) 31001);
        values.put("businessUnitCode", "SYN1");
        values.put("businessUnitName", "Synthetic Header BU");
        values.put("accountNumber", "SYNTHETIC-RESPONDENT");
        values.put("casefileType", "REMO In");
        values.put("accountStatus", "L");
        values.put("respondentForenames", "Synthetic");
        values.put("respondentSurname", "Respondent");
        values.put("accountBalance", new BigDecimal("123.45"));
        values.put("totalArrears", new BigDecimal("67.89"));
        values.put("dateArrearsLastUpdated", LocalDateTime.parse("2026-02-28T23:59:58"));
        values.put("versionNumber", 7L);
        return values;
    }
}
