package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import uk.gov.hmcts.opal.common.exception.OpalApiException;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountUpdateSchemaTest {
    private static OpenApiSchemaValidator schemas;
    private static final String FORM = """
        {"applicantDetails":{"party_details":{"organisation":false,"individual_details":{
        "surname":"Synthetic","restrict_personal_information":false}},
        "address":{"address_line_1":"Synthetic address","country_id":1},
        "aliases":[{"sequence_number":1,"organisation_name":"Synthetic alias"}]}}
        """;

    @BeforeAll
    static void loadSchemas() throws IOException {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsSurnameOnlyPersonAndNewOrganisationAlias() {
        assertThatCode(() -> schemas.validate("ApplicantAccountUpdateRequest", bytes(FORM)))
            .doesNotThrowAnyException();
    }

    @Test
    void rejectsServerOwnedAccountNumber() {
        assertThatThrownBy(() -> schemas.validate("ApplicantAccountUpdateRequest",
            bytes(FORM.replace("\"applicantDetails\":{", "\"applicantDetails\":{\"account_number\":\"changed\","))))
            .isInstanceOf(OpalApiException.class);
    }

    @Test
    void rejectsMissingCompleteGroup() {
        assertThatThrownBy(() -> schemas.validate("ApplicantAccountUpdateRequest", bytes("{}")))
            .isInstanceOf(OpalApiException.class);
    }

    private static byte[] bytes(String value) {
        return value.getBytes(StandardCharsets.UTF_8);
    }
}
