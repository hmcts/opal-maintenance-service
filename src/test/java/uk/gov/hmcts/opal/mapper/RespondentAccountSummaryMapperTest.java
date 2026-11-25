package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountSummaryProjection;

import java.time.LocalDate;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static java.util.Map.entry;

class RespondentAccountSummaryMapperTest {

    private final RespondentAccountSummaryMapper mapper = new RespondentAccountSummaryMapperImpl();
    private final JsonMapper json = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();

    @ParameterizedTest
    @CsvSource({
        "9007199254740993,9007199254740993",
        "9223372036854775807,9223372036854775807"
    })
    void preservesAllIdentifierDigitsAsJsonStrings(long id, String expected) {
        var response = mapper.toResponse(projection(Map.of(
            "respondentAccountId", id, "respondentCountryId", id,
            "applicantAccountPartyId", id, "applicantPartyId", id, "applicantAccountId", id,
            "centralAuthorityId", id, "applicantOrganisation", false)), LocalDate.of(2026, 11, 25));
        var tree = json.valueToTree(response);
        for (String path : new String[] {"/respondent_account_id", "/address_details/country_id",
            "/applicant_account_party/applicant_account_party_id", "/applicant_account_party/applicant_party_id",
            "/applicant_account_party/applicant_account_id", "/authority/central_authority_id"}) {
            assertThat(tree.at(path).isString()).as(path).isTrue();
            assertThat(tree.at(path).asString()).as(path).isEqualTo(expected);
        }
    }

    @ParameterizedTest
    @CsvSource({
        "2000-06-15,2026-06-14,25",
        "2000-06-15,2026-06-15,26",
        "2000-06-15,2026-06-16,26",
        "2000-02-29,2024-02-28,23",
        "2000-02-29,2024-02-29,24",
        "2000-02-29,2025-02-28,24",
        "2000-02-29,2025-03-01,25",
        "2026-06-15,2026-06-15,0"
    })
    void calculatesCompletedYearsOnBirthdayAndLeapBoundaries(String dob, String date, String expected) {
        var response = mapper.toResponse(projection(Map.of(
            "respondentBirthDate", LocalDate.parse(dob))), LocalDate.parse(date));
        assertThat(response.getIndividualDetails().getAge()).isEqualTo(expected);
    }

    @Test
    void omitsAgeWithoutDobAndIncludesAnExplicitNullEnforcementObject() {
        var response = mapper.toResponse(projection(Map.of()), LocalDate.of(2026, 6, 15));
        var tree = json.valueToTree(response);
        assertThat(tree.at("/individual_details").has("age")).isFalse();
        assertThat(tree.at("/individual_details").has("date_of_birth")).isFalse();
        assertThat(tree.has("enforcement_status_summary")).isTrue();
        assertThat(tree.get("enforcement_status_summary").isNull()).isTrue();
        assertThat(tree.at("/address_details").has("country_id")).isFalse();
        assertThat(tree.at("/authority").has("central_authority_id")).isFalse();
    }

    @Test
    void organisationProjectionOmitsIndividualOnlyAndUnscopedInformation() {
        var response = mapper.toResponse(projection(Map.ofEntries(
            entry("respondentAccountId", 5000000001L), entry("respondentSurname", "Synthetic Respondent"),
            entry("applicantAccountId", 5000000002L), entry("applicantPartyId", 5000000003L),
            entry("applicantOrganisation", true), entry("applicantOrganisationName", "Synthetic Organisation"),
            entry("applicantSurname", "HIDDEN_INDIVIDUAL_VALUE"),
            entry("applicantRestrictPersonalInformation", true))), LocalDate.of(2026, 6, 15));
        var tree = json.valueToTree(response);
        var applicant = tree.get("applicant_account_party");
        assertThat(tree.get("respondent_account_id").asString()).isEqualTo("5000000001");
        assertThat(applicant.get("applicant_account_id").asString()).isEqualTo("5000000002");
        assertThat(applicant.has("applicant_account_party_id")).isFalse();
        assertThat(applicant.at("/party_details/organisation_details/organisation_name").asString())
            .isEqualTo("Synthetic Organisation");
        assertThat(applicant.at("/party_details").has("individual_details")).isFalse();
        assertThat(applicant.has("contact_details")).isFalse();
        assertThat(applicant.has("address")).isFalse();
        assertThat(applicant.has("bank_account_details")).isFalse();
        assertThat(applicant.has("third_party_details")).isFalse();
        assertThat(applicant.toString()).doesNotContain("HIDDEN_INDIVIDUAL_VALUE");
    }

    private static RespondentAccountSummaryProjection projection(Map<String, Object> values) {
        return new SpelAwareProxyProjectionFactory().createProjection(RespondentAccountSummaryProjection.class, values);
    }
}
