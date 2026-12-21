package uk.gov.hmcts.opal.openapi;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountNoteResponseContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator schemas;

    @BeforeAll
    static void loadSchema() throws IOException {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @AfterAll
    static void releaseSchema() {
        schemas = null;
    }

    @Test
    void acceptsSavedNoteWithServerMetadataAndStringIdentifiers() {
        assertThatCode(() -> validate(response())).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"note_id", "record_type", "record_id", "note_type", "note_text", "posted_by",
        "posted_by_name", "posted_date"})
    void requiresSavedDataAndServerMetadata(String property) {
        var missing = response();
        missing.remove(property);
        assertThatThrownBy(() -> validate(missing)).isInstanceOf(OpalApiException.class);
        assertThatThrownBy(() -> validate(response().putNull(property))).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"note_id", "record_id", "posted_by"})
    void rejectsNumericIdentifiers(String property) {
        assertThatThrownBy(() -> validate(response().put(property, 9007199254760001L)))
            .isInstanceOf(OpalApiException.class);
    }

    @Test
    void rejectsInvalidTimeAndUndocumentedFields() {
        assertThatThrownBy(() -> validate(response().put("posted_date", "yesterday")))
            .isInstanceOf(OpalApiException.class);
        assertThatThrownBy(() -> validate(response().put("version_number", "8")))
            .isInstanceOf(OpalApiException.class);
    }

    private static ObjectNode response() {
        return JSON.createObjectNode().put("note_id", "9007199254760001")
            .put("record_type", "respondent account").put("record_id", "958001").put("note_type", "NT")
            .put("note_text", "  Please telephone.\n").put("posted_by", "BUU-1")
            .put("posted_by_name", "David Morgan").put("posted_date", "2026-12-15T10:30:00.123456Z");
    }

    private static void validate(ObjectNode body) {
        schemas.validate("NoteAddResponse", JSON.writeValueAsBytes(body));
    }
}
