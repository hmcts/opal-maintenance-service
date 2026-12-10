package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountResponseValidatorTest {

    private static RespondentAccountResponseValidator validator;

    @BeforeAll
    static void loadSchema() throws IOException {
        var schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
        validator = new RespondentAccountResponseValidator(schemas, JsonMapper.builder().build());
    }

    @Test
    void partySchemaFailureIsSafeServerFailure() {
        assertThatThrownBy(() -> validator.validate(new RespondentAccountPartyResponse()))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid Respondent account party").hasNoCause();
    }

    @Test
    void partySerialisationFailureIsSafeServerFailure() {
        var broken = new RespondentAccountPartyResponse() {
            @Override
            public String getVersionNumber() {
                throw new IllegalStateException("SYNTHETIC_PRIVATE_ACCOUNT_VALUE");
            }
        };
        assertThatThrownBy(() -> validator.validate(broken)).isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid Respondent account party").hasNoCause();
    }

    @Test
    void replacementSchemaFailureIsSafeServerFailure() {
        assertThatThrownBy(() -> validator.validate(new RespondentAccountReplacePartyResponse()))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid Respondent account party replacement").hasNoCause();
    }

    @Test
    void replacementSerialisationFailureIsSafeServerFailure() {
        var broken = new RespondentAccountReplacePartyResponse() {
            @Override
            public String getVersionNumber() {
                throw new IllegalStateException("PRIVATE_REPLACEMENT_RESPONSE");
            }
        };
        assertThatThrownBy(() -> validator.validate(broken)).isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid Respondent account party replacement").hasNoCause();
    }
}
