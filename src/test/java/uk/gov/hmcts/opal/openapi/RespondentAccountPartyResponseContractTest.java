package uk.gov.hmcts.opal.openapi;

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
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountPartyResponseContractTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsCompletePartyAndAbsentOptionalGroups() {
        assertThatCode(() -> validate(validParty())).doesNotThrowAnyException();
        var value = validParty();
        var party = (ObjectNode) value.get("respondent_account_party");
        party.remove("contact_details");
        party.remove("employment_details");
        party.remove("third_party_details");
        individual(value).putArray("aliases");
        individual(value).remove("date_of_birth");
        individual(value).remove("age");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"/respondent_account_id", "/version_number",
        "/respondent_account_party/respondent_account_party_id", "/respondent_account_party/party_id",
        "/respondent_account_party/individual_details/aliases/0/alias_id",
        "/respondent_account_party/address_details/country_id"})
    void rejectsNumericIdsAndVersion(String path) {
        var value = validParty();
        parent(value, path).put(field(path), 9007199254740993L);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/respondent_account_id", "/version_number", "/respondent_account_party",
        "/respondent_account_party/respondent_account_party_id", "/respondent_account_party/party_id",
        "/respondent_account_party/individual_details", "/respondent_account_party/individual_details/forenames",
        "/respondent_account_party/individual_details/surname",
        "/respondent_account_party/individual_details/restrict_personal_information",
        "/respondent_account_party/individual_details/aliases", "/respondent_account_party/address_details",
        "/respondent_account_party/address_details/address_line_1",
        "/respondent_account_party/address_details/country_id",
        "/respondent_account_party/address_details/country_name"})
    void requiresIndividualNamesAddressAndAliases(String path) {
        var missing = validParty();
        parent(missing, path).remove(field(path));
        assertThatThrownBy(() -> validate(missing)).isInstanceOf(OpalApiException.class);
        var explicitNull = validParty();
        parent(explicitNull, path).putNull(field(path));
        assertThatThrownBy(() -> validate(explicitNull)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void enforcesConditionalRestrictionReason() {
        var value = validParty();
        individual(value).put("restrict_personal_information", true);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
        individual(value).put("restriction_reason", "Synthetic restricted state");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
        individual(value).put("restriction_reason", "  ");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
        individual(value).put("restrict_personal_information", false);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"date_of_birth", "age"})
    void requiresDateOfBirthAndAgeTogether(String field) {
        var value = validParty();
        individual(value).remove(field);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"contact_details", "employment_details", "third_party_details"})
    void rejectsNullOrEmptyOptionalGroups(String field) {
        var value = validParty();
        var party = (ObjectNode) value.get("respondent_account_party");
        party.putNull(field);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
        party.putObject(field);
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"date", "age", "email", "blank-name", "blank-country", "sequence", "organisation",
        "additional", "negative-version"})
    void validatesDatesEmailsAndAliasBounds(String scenario) {
        var value = validParty();
        switch (scenario) {
            case "date" -> individual(value).put("date_of_birth", "2026-02-30");
            case "age" -> individual(value).put("age", 26);
            case "email" -> ((ObjectNode) value.at("/respondent_account_party/contact_details"))
                .put("primary_email_address", "invalid-email");
            case "blank-name" -> individual(value).put("forenames", "  ");
            case "blank-country" -> ((ObjectNode) value.at("/respondent_account_party/address_details"))
                .put("country_name", " ");
            case "sequence" -> ((ObjectNode) value.at("/respondent_account_party/individual_details/aliases/0"))
                .put("sequence_number", 0);
            case "organisation" -> ((ObjectNode) value.at("/respondent_account_party/individual_details/aliases/0"))
                .put("organisation_name", "Synthetic Organisation");
            case "additional" -> value.put("unrecognised", "synthetic");
            case "negative-version" -> value.put("version_number", "-1");
            default -> throw new IllegalArgumentException("Unexpected scenario");
        }
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void acceptsFiveSavedAliasesWithDuplicateSequencesButRejectsSix() {
        var value = validParty();
        var aliases = individual(value).putArray("aliases");
        for (int i = 0; i < 5; i++) {
            aliases.addObject().put("alias_id", Long.toString(920201L + i)).put("sequence_number", 1)
                .put("forenames", "Synthetic").put("surname", "Alias");
        }
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
        aliases.addObject().put("alias_id", "920206").put("sequence_number", 5)
            .put("forenames", "Synthetic").put("surname", "Sixth");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    private static ObjectNode individual(ObjectNode value) {
        return (ObjectNode) value.at("/respondent_account_party/individual_details");
    }

    private static ObjectNode parent(ObjectNode value, String path) {
        return (ObjectNode) value.at(path.substring(0, path.lastIndexOf('/')));
    }

    private static String field(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static ObjectNode validParty() {
        return (ObjectNode) JSON.readTree("""
            {
              "respondent_account_id":"9007199254740993", "version_number":"7",
              "respondent_account_party": {
                "respondent_account_party_id":"920101", "party_id":"920011",
                "individual_details": {
                  "forenames":"Synthetic", "surname":"Respondent", "date_of_birth":"2000-03-01", "age":"26",
                  "restrict_personal_information":false,
                  "aliases":[{"alias_id":"920201", "sequence_number":1, "forenames":"Synthetic", "surname":"Alias"}]
                },
                "address_details":{"address_line_1":"Synthetic address", "country_id":"920021",
                  "country_name":"Synthetic Country"},
                "contact_details":{"primary_email_address":"synthetic@example.com"},
                "employment_details":{"employer_name":"Synthetic Employer", "employer_address":{
                  "address_line_1":"Synthetic work address", "country_id":"920022", "country_name":"Synthetic Work"}},
                "third_party_details":{"name":"Synthetic Contact", "relationship":"Synthetic relation", "address":{
                  "address_line_1":"Synthetic contact address",
                  "country_id":"920023", "country_name":"Synthetic Contact"}}
              }
            }
            """);
    }

    private static void validate(ObjectNode value) {
        validator.validate("RespondentAccountPartyResponse", value.toString().getBytes(StandardCharsets.UTF_8));
    }
}
