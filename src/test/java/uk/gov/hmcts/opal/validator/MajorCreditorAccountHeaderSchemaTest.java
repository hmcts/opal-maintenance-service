package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.MajorCreditorAccountHeaderSummaryResponse;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MajorCreditorAccountHeaderSchemaTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator schemas;

    @BeforeAll
    static void loadSchema() throws Exception {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void headerHasExactlyNineRequiredNonNullProperties() {
        assertThatCode(() -> validate(valid())).doesNotThrowAnyException();
        var body = valid();
        body.put("central_authority", true);
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"creditor_account_id", "account_number", "account_type", "major_creditor_id",
        "major_creditor_name", "business_unit_id", "version", "awaiting_payout", "payment_hold"})
    void requiresEachFieldAndRejectsNull(String field) {
        var body = valid();
        body.remove(field);
        rejects(body);
        body.putNull(field);
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-12.34", "0", "12.34"})
    void acceptsSignedOrZeroMonetaryResult(String amount) {
        var body = valid();
        body.put("awaiting_payout", new BigDecimal(amount));
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @Test
    void rejectsFractionalCentPayout() {
        var body = valid();
        body.put("awaiting_payout", new BigDecimal("0.001"));
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "01", "invalid"})
    void rejectsNonPositiveOrNonCanonicalAccountId(String id) {
        var body = valid();
        body.put("creditor_account_id", id);
        rejects(body);
    }

    @Test
    void requiresStringAccountIdAndNumericMasterId() {
        var body = valid();
        body.put("creditor_account_id", 101);
        rejects(body);
        body = valid();
        body.put("major_creditor_id", "201");
        rejects(body);
    }

    @Test
    void rejectsWrongAccountTypeLabel() {
        var body = valid();
        body.put("account_type", "MJ");
        rejects(body);
    }

    @Test
    void preservesBothStoredHoldValues() {
        var body = valid();
        body.put("payment_hold", true);
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        body.put("payment_hold", false);
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @Test
    void boundsBusinessUnitMasterIdAndVersionToTheirDeclaredTypes() {
        var body = valid();
        body.put("business_unit_id", 32768);
        rejects(body);
        body = valid();
        body.put("major_creditor_id", BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE));
        rejects(body);
        body = valid();
        body.put("version", BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE));
        rejects(body);
        body = valid();
        body.put("version", -1);
        rejects(body);
        body.put("version", 0);
        var zeroVersion = body;
        assertThatCode(() -> validate(zeroVersion)).doesNotThrowAnyException();
    }

    @Test
    void generatedResponsePreservesWireTypesNegativeMoneyAndStoredHold() {
        var body = valid();
        body.put("awaiting_payout", new BigDecimal("-12.34"));
        body.put("payment_hold", true);
        var response = JSON.treeToValue(body, MajorCreditorAccountHeaderSummaryResponse.class);
        ObjectNode serialized = JSON.valueToTree(response);
        assertThatCode(() -> validate(serialized)).doesNotThrowAnyException();
        assertThat(serialized.size()).isEqualTo(9);
        assertThat(serialized.path("creditor_account_id").isString()).isTrue();
        assertThat(serialized.path("major_creditor_id").isIntegralNumber()).isTrue();
        assertThat(response.getCreditorAccountId()).isEqualTo("101");
        assertThat(response.getMajorCreditorId()).isEqualTo(201L);
        assertThat(response.getBusinessUnitId()).isEqualTo((short) 44);
        assertThat(response.getVersion()).isEqualTo(3L);
        assertThat(response.getAwaitingPayout()).isEqualByComparingTo("-12.34");
        assertThat(response.getPaymentHold()).isTrue();
    }

    private static void rejects(ObjectNode body) {
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    private static void validate(ObjectNode body) {
        schemas.validate("MajorCreditorAccountHeaderSummaryResponse", JSON.writeValueAsBytes(body));
    }

    private static ObjectNode valid() {
        return (ObjectNode) JSON.readTree("""
            {"creditor_account_id":"101","account_number":"SYNTHETIC101",
             "account_type":"Major creditor","major_creditor_id":201,
             "major_creditor_name":"Synthetic organisation","business_unit_id":44,
             "version":3,"awaiting_payout":12.34,"payment_hold":false}
            """);
    }
}
