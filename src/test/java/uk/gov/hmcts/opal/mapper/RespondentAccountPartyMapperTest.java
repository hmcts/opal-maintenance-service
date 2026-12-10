package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyAlias;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyFixture.row;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyFixture.withoutEmployment;

class RespondentAccountPartyMapperTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator schemas;
    private final RespondentAccountPartyMapper mapper = new RespondentAccountPartyMapperImpl();

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void mapsPutResponseDirectlyFromStoredRowsIncludingAssociatedRecordIds() {
        var stored = uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.stored();
        var response = mapper.toReplacementResponse(stored.rows(), LocalDate.parse("2026-12-02"));
        assertThat(response.getRespondentAccountId()).isEqualTo("930001");
        assertThat(response.getVersionNumber()).isEqualTo("7");
        assertThat(response.getDebtorDetailId()).isEqualTo("930301");
        assertThat(response.getThirdPartyContactId()).isEqualTo("930401");
        assertThat(response.getRespondentAccountParty().getRespondentAccountPartyId()).isEqualTo("930101");
        var individual = response.getRespondentAccountParty().getIndividualDetails();
        assertThat(individual.getAge()).isEqualTo("40");
        assertThat(individual.getAliases()).singleElement().satisfies(alias ->
            assertThat(alias.getAliasId()).isEqualTo("930501"));
    }

    @Test
    void mapsEverySavedField() {
        var response = response(Map.of());
        assertThat(JSON.<JsonNode>valueToTree(response)).isEqualTo(JSON.readTree("""
            {
              "respondent_account_id":"920001", "version_number":"7",
              "respondent_account_party": {
                "respondent_account_party_id":"920101", "party_id":"920011",
                "individual_details": {"title":"Mr", "forenames":"Synthetic", "surname":"Respondent",
                  "date_of_birth":"2000-03-01", "age":"26",
                  "national_insurance_number":"Synthetic nationalInsuranceNumber",
                  "other_personal_information":"Synthetic otherPersonalInformation",
                  "restrict_personal_information":true, "restriction_reason":"Synthetic restrictionReason",
                  "aliases":[]},
                "address_details": {"address_line_1":"Synthetic addressLine1",
                  "address_line_2":"Synthetic addressLine2", "address_line_3":"Synthetic addressLine3",
                  "address_line_4":"Synthetic addressLine4", "address_line_5":"Synthetic addressLine5",
                  "postcode":"Synthetic postcode", "country_id":"920021", "country_name":"Synthetic countryName"},
                "contact_details": {"primary_email_address":"primary@example.com",
                  "secondary_email_address":"secondary@example.com",
                  "main_telephone_number":"Synthetic mainTelephoneNumber",
                  "other_telephone_number":"Synthetic otherTelephoneNumber"},
                "employment_details": {"employer_name":"Synthetic employerName",
                  "employee_reference":"Synthetic employeeReference", "employer_email_address":"employer@example.com",
                  "employer_telephone_number":"Synthetic employerTelephoneNumber", "employer_address":{
                    "address_line_1":"Synthetic employerAddressLine1",
                    "address_line_2":"Synthetic employerAddressLine2",
                    "address_line_3":"Synthetic employerAddressLine3",
                    "address_line_4":"Synthetic employerAddressLine4",
                    "address_line_5":"Synthetic employerAddressLine5", "postcode":"Synthetic employerPostcode",
                    "country_id":"920022", "country_name":"Synthetic employerCountryName"}},
                "third_party_details": {"name":"Synthetic thirdPartyName",
                "relationship":"Synthetic thirdPartyRelationship",
                  "reference":"Synthetic thirdPartyReference", "address":{
                    "address_line_1":"Synthetic thirdPartyAddressLine1",
                    "address_line_2":"Synthetic thirdPartyAddressLine2",
                    "address_line_3":"Synthetic thirdPartyAddressLine3",
                    "address_line_4":"Synthetic thirdPartyAddressLine4",
                    "address_line_5":"Synthetic thirdPartyAddressLine5", "postcode":"Synthetic thirdPartyPostcode",
                    "country_id":"920023", "country_name":"Synthetic thirdPartyCountryName"}}
              }
            }
            """));
        validate(response);
    }

    @Test
    void mapsLargeIdsSavedAliasAndTextWithoutTruncation() {
        var values = new HashMap<String, Object>();
        for (String key : new String[] {"respondentAccountId", "respondentAccountPartyId", "partyId", "expectedPartyId",
            "countryId", "joinedCountryId", "employerCountryId", "joinedEmployerCountryId", "thirdPartyCountryId",
            "joinedThirdPartyCountryId", "aliasId"}) {
            values.put(key, 9007199254740993L);
        }
        values.put("aliasSequenceNumber", 5);
        values.put("aliasForenames", "Synthetic alias forenames");
        values.put("aliasSurname", "Synthetic alias surname");
        values.put("restrictionReason", "Synthetic ".repeat(100));
        var result = response(values);
        var json = JSON.valueToTree(result);
        for (String path : new String[] {"/respondent_account_id",
            "/respondent_account_party/respondent_account_party_id",
            "/respondent_account_party/party_id", "/respondent_account_party/address_details/country_id",
            "/respondent_account_party/employment_details/employer_address/country_id",
            "/respondent_account_party/third_party_details/address/country_id",
            "/respondent_account_party/individual_details/aliases/0/alias_id"}) {
            assertThat(json.at(path).isString()).as(path).isTrue();
            assertThat(json.at(path).asString()).as(path).isEqualTo("9007199254740993");
        }
        var individual = result.getRespondentAccountParty().getIndividualDetails();
        assertThat(individual.getRestrictionReason()).hasSize(1000);
        assertThat(individual.getAliases().getFirst().getSequenceNumber()).isEqualTo(5);
        assertThat(individual.getAliases().getFirst().getForenames()).isEqualTo("Synthetic alias forenames");
        assertThat(individual.getAliases().getFirst().getSurname()).isEqualTo("Synthetic alias surname");
        validate(result);
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    void mapsAllOptionalGroupCombinations(boolean employer, boolean thirdParty) {
        var values = new HashMap<String, Object>();
        if (!employer) {
            values.putAll(withoutEmployment());
        }
        if (!thirdParty) {
            values.put("thirdPartyContactId", null);
            values.put("joinedThirdPartyContactId", null);
        }
        var result = response(values);
        var party = result.getRespondentAccountParty();
        assertThat(party.getEmploymentDetails() != null).isEqualTo(employer);
        assertThat(party.getThirdPartyDetails() != null).isEqualTo(thirdParty);
        assertThat(party.getIndividualDetails().getOtherPersonalInformation())
            .isEqualTo("Synthetic otherPersonalInformation");
        validate(result);
    }

    @Test
    void mapsPartialEmploymentSoTheResponseSchemaCanRejectIt() {
        var values = withoutEmployment();
        values.put("employeeReference", "EMP-EXAMPLE");

        var result = response(values);

        assertThat(result.getRespondentAccountParty().getEmploymentDetails()).isNotNull();
        assertThat(result.getRespondentAccountParty().getEmploymentDetails().getEmployeeReference())
            .isEqualTo("EMP-EXAMPLE");
        assertThatThrownBy(() -> validate(result)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void omitsAbsentGroupsAndScalars() {
        var values = withoutEmployment();
        for (String field : new String[] {"primaryEmailAddress", "secondaryEmailAddress", "mainTelephoneNumber",
            "otherTelephoneNumber", "thirdPartyContactId", "joinedThirdPartyContactId", "dateOfBirth", "title",
            "nationalInsuranceNumber", "otherPersonalInformation"}) {
            values.put(field, null);
        }
        values.put("restrictPersonalInformation", false);
        var result = response(values);
        JsonNode party = JSON.valueToTree(result).get("respondent_account_party");
        assertThat(party.has("contact_details")).isFalse();
        assertThat(party.has("employment_details")).isFalse();
        assertThat(party.has("third_party_details")).isFalse();
        for (String field : new String[] {"date_of_birth", "age", "title", "national_insurance_number",
            "other_personal_information", "restriction_reason"}) {
            assertThat(party.get("individual_details").has(field)).as(field).isFalse();
        }
        assertThat(party.at("/individual_details/aliases").isArray()).isTrue();
        assertThat(party.at("/individual_details/aliases").size()).isZero();
        validate(result);
    }

    @ParameterizedTest
    @ValueSource(strings = {"primaryEmailAddress", "secondaryEmailAddress", "mainTelephoneNumber",
        "otherTelephoneNumber"})
    void returnsContactWhenAnySingleStoredContactFieldExists(String present) {
        Map<String, Object> values = new HashMap<>();
        for (String field : new String[] {"primaryEmailAddress", "secondaryEmailAddress", "mainTelephoneNumber",
            "otherTelephoneNumber"}) {
            values.put(field, field.equals(present) ? "synthetic@example.com" : null);
        }
        var result = response(values);
        assertThat(result.getRespondentAccountParty().getContactDetails()).isNotNull();
        assertThat(JSON.valueToTree(result).at("/respondent_account_party/contact_details").size()).isEqualTo(1);
        validate(result);
    }

    @ParameterizedTest
    @CsvSource({"2000-03-01,2026-02-28,25", "2000-03-01,2026-03-01,26", "2000-03-01,2026-03-02,26",
        "2000-02-29,2025-02-28,24", "2000-02-29,2025-03-01,25", "2000-02-29,2024-02-28,23",
        "2000-02-29,2024-02-29,24", "2026-03-01,2026-03-01,0"})
    void derivesAgeAtBirthdayAndLeapBoundaries(String dob, String today, String age) {
        var result = mapper.toResponse(List.of(row(Map.of("dateOfBirth", LocalDate.parse(dob)))),
            LocalDate.parse(today));
        assertThat(result.getRespondentAccountParty().getIndividualDetails().getAge()).isEqualTo(age);
        assertThat(JSON.valueToTree(result).at("/respondent_account_party/individual_details/date_of_birth").asString())
            .isEqualTo(dob);
        validate(result);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 5})
    void mapsZeroOneAndFiveAliases(int count) {
        var rows = count == 0 ? List.of(row(Map.of())) : IntStream.range(0, count)
            .mapToObj(i -> row(Map.of("aliasId", 920201L + i, "aliasSequenceNumber", i + 1,
                "aliasForenames", "James", "aliasSurname", "Taylor")))
            .toList();

        var response = mapper.toResponse(rows, LocalDate.parse("2026-03-01"));
        var aliases = response.getRespondentAccountParty().getIndividualDetails().getAliases();
        assertThat(aliases).hasSize(count);
        for (int i = 0; i < count; i++) {
            assertThat(aliases.get(i).getAliasId()).isEqualTo(Long.toString(920201L + i));
            assertThat(aliases.get(i).getSequenceNumber()).isEqualTo(i + 1);
        }
        validate(response);
    }

    @Test
    void preservesTheDatabaseAliasOrderWhenIdsHaveDifferentWidths() {
        // SQL orders equal sequence numbers using BIGINT IDs, before JSON converts them into strings.
        var rows = List.of(9L, 10L, 9007199254740993L).stream()
            .map(id -> row(Map.of("aliasId", id, "aliasSequenceNumber", 1,
                "aliasForenames", "James", "aliasSurname", "Taylor")))
            .toList();
        var response = mapper.toResponse(rows, LocalDate.parse("2026-03-01"));

        assertThat(response.getRespondentAccountParty().getIndividualDetails().getAliases())
            .extracting(RespondentAccountPartyAlias::getAliasId)
            .containsExactly("9", "10", "9007199254740993");
        validate(response);
    }

    private RespondentAccountPartyResponse response(Map<String, Object> values) {
        return mapper.toResponse(List.of(row(values)), LocalDate.parse("2026-03-01"));
    }

    private static void validate(RespondentAccountPartyResponse response) {
        schemas.validate("RespondentAccountPartyResponse", JSON.writeValueAsBytes(response));
    }
}
