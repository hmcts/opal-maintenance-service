package uk.gov.hmcts.opal.openapi;

import jakarta.validation.Validation;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.NoteAddRequest;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountNoteRequestContractTest {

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

    @ParameterizedTest
    @ValueSource(strings = {"respondent account", "applicant account", "minor creditor account"})
    void acceptsSupportedAccountContexts(String type) {
        var body = request("Please telephone before the next payment.");
        note(body).put("record_type", type).put("record_id", "9007199254760001");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @Test
    void acceptsWhitespaceAndUnicodeAtTheCharacterLimit() {
        for (String text : new String[] {" ", " ".repeat(1000), "\t \n", "😀".repeat(1000)}) {
            assertThatCode(() -> validate(request(text))).doesNotThrowAnyException();
        }
    }

    @Test
    void rejectsEmptyOverLimitAndUnstorableText() {
        for (String text : new String[] {"", "a".repeat(1001), "😀".repeat(1001), "before\u0000after"}) {
            assertThatThrownBy(() -> validate(request(text))).isInstanceOf(OpalApiException.class);
        }
    }

    @Test
    void generatedBindingAndBeanValidationPreserveUnicodeAndWhitespace() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            for (String text : new String[] {"  Please telephone.\n", " ".repeat(1000), "😀".repeat(1000)}) {
                var body = request(text);
                validate(body);
                var bound = JSON.readValue(JSON.writeValueAsBytes(body), NoteAddRequest.class);
                assertThat(bound.getNote().getNoteText()).isEqualTo(text);
                assertThat(factory.getValidator().validate(bound)).isEmpty();
            }
            var tooLong = JSON.readValue(JSON.writeValueAsBytes(request("😀".repeat(1001))), NoteAddRequest.class);
            assertThat(factory.getValidator().validate(tooLong)).isNotEmpty();
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"note", "note/record_type", "note/record_id", "note/note_type", "note/note_text"})
    void rejectsMissingAndNullRequiredFields(String path) {
        var missing = request("A standard note.");
        var explicitNull = request("A standard note.");
        String field = path.substring(path.lastIndexOf('/') + 1);
        ObjectNode missingOwner = path.contains("/") ? note(missing) : missing;
        ObjectNode nullOwner = path.contains("/") ? note(explicitNull) : explicitNull;
        missingOwner.remove(field);
        nullOwner.putNull(field);
        assertThatThrownBy(() -> validate(missing)).isInstanceOf(OpalApiException.class);
        assertThatThrownBy(() -> validate(explicitNull)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"note_id", "posted_by", "posted_by_name", "posted_date", "unexpected"})
    void rejectsClientOverridesAndUnknownProperties(String property) {
        var nested = request("A standard note.");
        note(nested).put(property, "client replacement");
        assertThatThrownBy(() -> validate(nested)).isInstanceOf(OpalApiException.class);
        var envelope = request("A standard note.");
        envelope.put(property, "client replacement");
        assertThatThrownBy(() -> validate(envelope)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "001", "1.5", "account", "12345678901234567890"})
    void rejectsMalformedAccountIdentifiers(String id) {
        var body = request("A standard note.");
        note(body).put("record_id", id);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void rejectsLegacyTypesPhysicalTypesAndWrongJsonTypes() {
        var legacy = request("A standard note.");
        note(legacy).put("note_type", "MN");
        assertThatThrownBy(() -> validate(legacy)).isInstanceOf(OpalApiException.class);
        var physical = request("A standard note.");
        note(physical).put("record_type", "creditor_accounts");
        assertThatThrownBy(() -> validate(physical)).isInstanceOf(OpalApiException.class);
        var numeric = request("A standard note.");
        note(numeric).put("record_id", 958001);
        assertThatThrownBy(() -> validate(numeric)).isInstanceOf(OpalApiException.class);
        var wrongText = request("A standard note.");
        note(wrongText).put("note_text", 42);
        assertThatThrownBy(() -> validate(wrongText)).isInstanceOf(OpalApiException.class);
        assertThatThrownBy(() -> validate(JSON.createObjectNode().put("note", "text")))
            .isInstanceOf(OpalApiException.class);
    }

    private static ObjectNode request(String text) {
        var body = JSON.createObjectNode();
        body.putObject("note").put("record_type", "respondent account").put("record_id", "958001")
            .put("note_type", "NT").put("note_text", text);
        return body;
    }

    private static ObjectNode note(ObjectNode body) {
        return (ObjectNode) body.get("note");
    }

    private static void validate(ObjectNode body) {
        schemas.validate("NoteAddRequest", JSON.writeValueAsBytes(body));
    }
}
