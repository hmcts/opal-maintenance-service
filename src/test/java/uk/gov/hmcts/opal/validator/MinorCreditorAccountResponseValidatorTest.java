package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorCreditorAccountResponseValidatorTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static MinorCreditorAccountResponseValidator validator;

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        var schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
        validator = new MinorCreditorAccountResponseValidator(schemas, JSON);
    }

    @Test
    void acceptsACompleteHeaderRepresentation() {
        var response = JSON.readValue("""
            {"creditor_account_id":"940001","account_number":"26000001D",
             "account_type":"Minor creditor","version_number":"7",
             "business_unit":{"business_unit_id":31004,"business_unit_code":"MC01",
                              "business_unit_name":"Example Minor Creditor Unit"},
             "party_details":{"party_id":"940011","organisation":false,
                              "individual_details":{"forenames":"Sarah","surname":"Walker"}},
             "awaiting_payout":125.35,"payment_hold":false}
            """, MinorCreditorAccountHeaderResponse.class);

        assertThatCode(() -> validator.validate(response)).doesNotThrowAnyException();
    }

    @Test
    void acceptsACompleteSummaryRepresentation() throws IOException {
        try (var input = getClass().getResourceAsStream("/account-details/minor-creditor-at-a-glance.json")) {
            var response = JSON.readValue(input, MinorCreditorAccountAtAGlanceResponse.class);

            assertThatCode(() -> validator.validate(response)).doesNotThrowAnyException();
        }
    }

    @Test
    void translatesSummarySerializationFailureWithoutLeakingItsCause() {
        var response = new MinorCreditorAccountAtAGlanceResponse() {
            @Override
            public String getVersionNumber() {
                throw new IllegalStateException("SYNTHETIC_PRIVATE_SERIALIZATION");
            }
        };

        assertThatThrownBy(() -> validator.validate(response))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid Minor Creditor account summary")
            .hasMessageNotContaining("SYNTHETIC_PRIVATE_SERIALIZATION")
            .hasNoCause();
    }

    @Test
    void translatesInvalidSummaryWithoutPayloadOrValidationCause() {
        var response = new MinorCreditorAccountAtAGlanceResponse()
            .respondentAccountNumber("SYNTHETIC_PRIVATE_MINOR_CREDITOR");

        assertThatThrownBy(() -> validator.validate(response))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid Minor Creditor account summary")
            .hasMessageNotContaining("SYNTHETIC_PRIVATE_MINOR_CREDITOR")
            .hasNoCause();
    }

    @Test
    void translatesInvalidStoredDataWithoutPayloadOrValidationCause() {
        var response = new MinorCreditorAccountHeaderResponse()
            .accountNumber("SYNTHETIC_PRIVATE_MINOR_CREDITOR");

        assertThatThrownBy(() -> validator.validate(response))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid Minor Creditor account header")
            .hasMessageNotContaining("SYNTHETIC_PRIVATE_MINOR_CREDITOR")
            .hasNoCause();
    }
}
