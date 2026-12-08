package uk.gov.hmcts.opal.openapi;

import jakarta.validation.Validation;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateRequest;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountUpdateRequestContractTest {
    private static OpenApiSchemaValidator schemas;

    @BeforeAll
    static void loadSchemas() throws IOException {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"case_type\":\"REMO In\"}", "{\"case_type\":\"REMO Out\"}",
        "{\"case_type\":\"REMO Out (CMS)\"}", "{\"account_comment\":\"\"}",
        "{\"authority\":{\"central_authority_id\":null,\"remo_reference\":null,\"ca_reference\":null}}",
        "{\"authority\":{\"central_authority_id\":\"9007199254741993\",\"remo_reference\":\"FR/2026/00482\","
            + "\"ca_reference\":\"CA/2026/01842\"}}"})
    void acceptsOneCompleteEditor(String json) {
        assertThatCode(() -> validate(json)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "[]", "null", "{\"account_comment\":null}", "{\"case_type\":null}",
        "{\"case_type\":\"Unknown\"}", "{\"case_type\":\"\"}", "{\"authority\":null}",
        "{\"authority\":{}}", "{\"case_type\":\"REMO In\",\"account_comment\":\"A comment\"}",
        "{\"account_comment\":\"A comment\",\"business_unit_id\":\"31003\"}",
        "{\"authority\":{\"central_authority_id\":null,\"remo_reference\":null}}",
        "{\"authority\":{\"central_authority_id\":null,\"remo_reference\":\"\",\"ca_reference\":null}}",
        "{\"authority\":{\"central_authority_id\":null,\"remo_reference\":null,\"ca_reference\":\"\"}}",
        "{\"authority\":{\"central_authority_id\":\"0\",\"remo_reference\":null,\"ca_reference\":null}}",
        "{\"authority\":{\"central_authority_id\":null,\"remo_reference\":null,\"ca_reference\":null,"
            + "\"central_authority_name\":\"Not writable\"}}"})
    void rejectsIncompleteOrInvalidEditors(String json) {
        assertThatThrownBy(() -> validate(json)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void enforcesDocumentedTextBoundariesWithoutTrimming() {
        validate("{\"account_comment\":\"" + "A".repeat(1000) + "\"}");
        assertThatThrownBy(() -> validate("{\"account_comment\":\"" + "A".repeat(1001) + "\"}"))
            .isInstanceOf(OpalApiException.class);
        validate(authority("R".repeat(20), "C".repeat(50)));
        validate(authority(" ", " "));
        assertThatThrownBy(() -> validate(authority("R".repeat(21), "C")))
            .isInstanceOf(OpalApiException.class);
        assertThatThrownBy(() -> validate(authority("R", "C".repeat(51))))
            .isInstanceOf(OpalApiException.class);
    }

    @Test
    void requiredNullableMembersBindAndBeanValidateAsNull() {
        String body = "{\"authority\":{\"central_authority_id\":null,\"remo_reference\":null,\"ca_reference\":null}}";
        var json = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();
        var request = json.readValue(body, RespondentAccountUpdateRequest.class);
        assertThat(request.getAuthority().getRemoReference().isPresent()).isTrue();
        assertThat(request.getAuthority().getRemoReference().get()).isNull();
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request)).isEmpty();
        }
    }

    @ParameterizedTest
    @CsvSource({"account_comment,1000", "remo_reference,20", "ca_reference,50"})
    void schemaAndBeanValidationUseUnicodeCharactersForTextLimits(String property, int limit) {
        var json = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            for (int length : new int[] {limit, limit + 1}) {
                String text = "😀".repeat(length);
                var body = json.createObjectNode();
                if (property.equals("account_comment")) {
                    body.put(property, text);
                } else {
                    body.putObject("authority").putNull("central_authority_id")
                        .put("remo_reference", "FR/2026/00482").put("ca_reference", "CA/2026/01842")
                        .put(property, text);
                }
                var request = json.readValue(body.toString(), RespondentAccountUpdateRequest.class);
                var violations = factory.getValidator().validate(request);
                if (length == limit) {
                    validate(body.toString());
                    assertThat(violations).as("%s at its Unicode character limit", property).isEmpty();
                } else {
                    assertThatThrownBy(() -> validate(body.toString())).isInstanceOf(OpalApiException.class);
                    assertThat(violations).as("%s above its Unicode character limit", property).isNotEmpty();
                }
            }
        }
    }

    private static String authority(String remo, String ca) {
        return "{\"authority\":{\"central_authority_id\":null,\"remo_reference\":\"" + remo
            + "\",\"ca_reference\":\"" + ca + "\"}}";
    }

    private static void validate(String body) {
        schemas.validate("RespondentAccountUpdateRequest", body.getBytes(StandardCharsets.UTF_8));
    }
}
