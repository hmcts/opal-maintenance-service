package uk.gov.hmcts.opal.openapi;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountReplacePartyResponseContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsSavedRepresentationWithAssociatedChildIds() {
        assertThatCode(() -> validate(RespondentAccountPartyReplacementFixture.savedResponse()))
            .doesNotThrowAnyException();
    }

    @Test
    void acceptsAbsentOptionalGroupsAndChildIds() {
        var body = RespondentAccountPartyReplacementFixture.savedResponse();
        body.remove("debtor_detail_id");
        body.remove("third_party_contact_id");
        var party = (ObjectNode) body.get("respondent_account_party");
        party.remove("employment_details");
        party.remove("third_party_details");
        party.remove("contact_details");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"debtor_detail_id", "third_party_contact_id", "respondent_account_id", "version_number"})
    void rejectsNumericIdsAndVersion(String field) {
        var body = RespondentAccountPartyReplacementFixture.savedResponse();
        body.put(field, 9007199254740993L);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void rejectsUnknownRootMembers() {
        var body = RespondentAccountPartyReplacementFixture.savedResponse();
        body.put("unexpected", "value");
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    private static void validate(ObjectNode value) {
        validator.validate("RespondentAccountReplacePartyResponse", JSON.writeValueAsBytes(value));
    }
}
