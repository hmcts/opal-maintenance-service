package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import uk.gov.hmcts.opal.common.exception.OpalApiException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountAliasSchemaTest {

    private static OpenApiSchemaValidator schemas;

    @BeforeAll
    static void loadSchemas() throws IOException {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"alias_id\":\"123\",\"sequence_number\":1,\"forenames\":\"Synthetic\",\"surname\":\"Alias\"}",
        "{\"alias_id\":\"124\",\"sequence_number\":5,\"organisation_name\":\"Synthetic organisation\"}"
    })
    void acceptsBothPublishedAliasShapesWithIdentityAndSequence(String alias) {
        assertThatCode(() -> schemas.validate("ApplicantAccountAlias", alias.getBytes(StandardCharsets.UTF_8)))
            .doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"alias_id\":\"123\",\"sequence_number\":1}",
        "{\"alias_id\":\"123\",\"sequence_number\":1,\"forenames\":\"Synthetic\"}",
        "{\"alias_id\":\"123\",\"sequence_number\":1,\"surname\":\"Alias\"}",
        """
            {"alias_id":"123","sequence_number":1,"forenames":"Synthetic","surname":"Alias",
             "organisation_name":"Synthetic organisation"}
            """,
        "{\"alias_id\":\"123\",\"sequence_number\":1,\"organisation_name\":\"Synthetic\",\"surname\":\"Alias\"}",
        "{\"alias_id\":\"123\",\"sequence_number\":1,\"organisation_name\":\"Synthetic\",\"forenames\":\"Alias\"}",
        "{\"sequence_number\":1,\"organisation_name\":\"Synthetic organisation\"}",
        "{\"alias_id\":\"123\",\"organisation_name\":\"Synthetic organisation\"}"
    })
    void rejectsIncompleteOrMixedAliasShapes(String alias) {
        assertThatThrownBy(() -> schemas.validate("ApplicantAccountAlias", alias.getBytes(StandardCharsets.UTF_8)))
            .isInstanceOf(OpalApiException.class);
    }
}
