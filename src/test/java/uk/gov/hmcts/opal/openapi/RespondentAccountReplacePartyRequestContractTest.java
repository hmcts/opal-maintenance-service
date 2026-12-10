package uk.gov.hmcts.opal.openapi;

import org.junit.jupiter.api.BeforeAll;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyRequest;
import uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountReplacePartyRequestContractTest {

    private static final String PARTY = "/respondent_account_party";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsCompleteReplacementWithExplicitNullValues() {
        assertThatCode(() -> validate(RespondentAccountPartyReplacementFixture.request())).doesNotThrowAnyException();
    }

    @Test
    void bindsAndBeanValidatesExplicitNullBusinessValues() {
        var body = RespondentAccountPartyReplacementFixture.request();
        var party = (ObjectNode) body.get("respondent_account_party");
        party.putNull("contact_details");
        party.putNull("employment_details");
        party.putNull("third_party_details");
        var individual = (ObjectNode) party.get("individual_details");
        individual.putNull("title");
        individual.putNull("date_of_birth");
        individual.putNull("national_insurance_number");
        individual.putNull("other_personal_information");
        var mapper = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();
        var request = mapper.treeToValue(body, RespondentAccountReplacePartyRequest.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            assertThat(factory.getValidator().validate(request)).isEmpty();
        }
    }

    @ParameterizedTest
    @MethodSource("requiredPaths")
    void rejectsOmittedEditableProperty(String path) {
        var body = RespondentAccountPartyReplacementFixture.request();
        parent(body, path).remove(field(path));
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/respondent_account_party", "/respondent_account_party/party_id",
        "/respondent_account_party/individual_details", "/respondent_account_party/address_details",
        "/respondent_account_party/individual_details/forenames",
        "/respondent_account_party/individual_details/surname",
        "/respondent_account_party/individual_details/restrict_personal_information",
        "/respondent_account_party/individual_details/aliases",
        "/respondent_account_party/individual_details/aliases/0/alias_id",
        "/respondent_account_party/individual_details/aliases/0/sequence_number",
        "/respondent_account_party/individual_details/aliases/0/forenames",
        "/respondent_account_party/individual_details/aliases/0/surname",
        "/respondent_account_party/address_details/address_line_1",
        "/respondent_account_party/address_details/country_id",
        "/respondent_account_party/employment_details/employer_name",
        "/respondent_account_party/employment_details/employer_address",
        "/respondent_account_party/third_party_details/name",
        "/respondent_account_party/third_party_details/relationship",
        "/respondent_account_party/third_party_details/address"})
    void rejectsNullMandatoryValues(String path) {
        var body = RespondentAccountPartyReplacementFixture.request();
        parent(body, path).putNull(field(path));
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/respondent_account_party/contact_details",
        "/respondent_account_party/employment_details", "/respondent_account_party/third_party_details",
        "/respondent_account_party/individual_details/title",
        "/respondent_account_party/individual_details/date_of_birth",
        "/respondent_account_party/individual_details/national_insurance_number",
        "/respondent_account_party/individual_details/other_personal_information",
        "/respondent_account_party/contact_details/main_telephone_number",
        "/respondent_account_party/contact_details/primary_email_address",
        "/respondent_account_party/address_details/postcode",
        "/respondent_account_party/employment_details/employee_reference",
        "/respondent_account_party/third_party_details/reference"})
    void acceptsExplicitNullOptionalBusinessValue(String path) {
        var body = RespondentAccountPartyReplacementFixture.request();
        parent(body, path).putNull(field(path));
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @Test
    void acceptsNewAliasWithoutGeneratedIdAndEmptyResultingAliasList() {
        var body = RespondentAccountPartyReplacementFixture.request();
        ((ObjectNode) body.at(PARTY + "/individual_details/aliases/0")).remove("alias_id");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        ((ObjectNode) body.at(PARTY + "/individual_details")).putArray("aliases");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @Test
    void requiresRestrictionReasonOnlyAsPopulatedValueWhenRestricted() {
        var body = RespondentAccountPartyReplacementFixture.request();
        var individual = (ObjectNode) body.at(PARTY + "/individual_details");
        individual.put("restrict_personal_information", true);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
        individual.put("restriction_reason", "Address disclosure restricted following safeguarding review.");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        individual.put("restrict_personal_information", false);
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"age", "country_name", "version_number", "numeric-id", "email", "date", "sequence",
        "six-aliases", "unknown"})
    void rejectsValuesOutsideTheWritableContract(String scenario) {
        var body = RespondentAccountPartyReplacementFixture.request();
        var party = (ObjectNode) body.get("respondent_account_party");
        var individual = (ObjectNode) party.get("individual_details");
        switch (scenario) {
            case "age" -> individual.put("age", "40");
            case "country_name" -> ((ObjectNode) party.get("address_details")).put("country_name", "United Kingdom");
            case "version_number" -> body.put("version_number", "7");
            case "numeric-id" -> party.put("party_id", 9007199254740993L);
            case "email" -> ((ObjectNode) party.get("contact_details")).put("primary_email_address", "invalid");
            case "date" -> individual.put("date_of_birth", "2026-02-30");
            case "sequence" -> ((ObjectNode) individual.get("aliases").get(0)).put("sequence_number", 6);
            case "six-aliases" -> {
                var aliases = individual.withArray("aliases");
                while (aliases.size() < 6) {
                    aliases.add(aliases.get(0).deepCopy());
                }
            }
            default -> party.put("unknown", true);
        }
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    private static Stream<String> requiredPaths() {
        var direct = Stream.of("", "/party_id", "/individual_details", "/address_details",
            "/contact_details", "/employment_details", "/third_party_details");
        var individual = Stream.of("title", "forenames", "surname", "date_of_birth", "national_insurance_number",
            "other_personal_information", "restrict_personal_information", "restriction_reason", "aliases")
            .map(name -> "/individual_details/" + name);
        var contact = Stream.of("primary_email_address", "secondary_email_address", "main_telephone_number",
            "other_telephone_number").map(name -> "/contact_details/" + name);
        var employer = Stream.of("employer_name", "employee_reference", "employer_email_address",
            "employer_telephone_number", "employer_address").map(name -> "/employment_details/" + name);
        var third = Stream.of("name", "relationship", "reference", "address")
            .map(name -> "/third_party_details/" + name);
        var addresses = Stream.of("/address_details", "/employment_details/employer_address",
            "/third_party_details/address").flatMap(prefix -> Stream.of("address_line_1", "address_line_2",
                "address_line_3", "address_line_4", "address_line_5", "postcode", "country_id")
                .map(name -> prefix + "/" + name));
        return Stream.of(direct, individual, contact, employer, third, addresses).flatMap(value -> value)
            .map(path -> PARTY + path);
    }

    private static ObjectNode parent(ObjectNode value, String path) {
        return (ObjectNode) value.at(path.substring(0, path.lastIndexOf('/')));
    }

    private static String field(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    private static void validate(ObjectNode value) {
        validator.validate("RespondentAccountReplacePartyRequest", JSON.writeValueAsBytes(value));
    }
}
