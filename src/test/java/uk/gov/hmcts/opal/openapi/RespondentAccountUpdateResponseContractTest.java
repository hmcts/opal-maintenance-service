package uk.gov.hmcts.opal.openapi;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAuthoritySummary;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountUpdateResponseContractTest {
    private static OpenApiSchemaValidator schemas;

    @BeforeAll
    static void loadSchemas() throws IOException {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void serializesOnlyTheSelectedGroupIncludingRemovals() {
        var json = JsonMapper.builder().build();
        var response = new RespondentAccountUpdateResponse().respondentAccountId("9007199254741993")
            .versionNumber("8").accountComment("");
        var comment = json.writeValueAsBytes(response);
        schemas.validate("RespondentAccountUpdateResponse", comment);
        assertThat(json.readTree(comment).size()).isEqualTo(3);
        response.accountComment(null).authority(new RespondentAccountAuthoritySummary());
        var authority = json.writeValueAsBytes(response);
        schemas.validate("RespondentAccountUpdateResponse", authority);
        assertThat(json.readTree(authority).get("authority").size()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"case_type\":\"REMO In\",\"account_comment\":\"\"",
        ",\"authority\":{\"central_authority_id\":\"1207\"}", ",\"account_comment\":null"})
    void rejectsMissingMultipleNullOrIncompleteResponseGroups(String group) {
        String body = "{\"respondent_account_id\":\"930001\",\"version_number\":\"8\"" + group + "}";
        assertThatThrownBy(() -> schemas.validate("RespondentAccountUpdateResponse",
            body.getBytes(StandardCharsets.UTF_8))).isInstanceOf(OpalApiException.class);
    }
}
