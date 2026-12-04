package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantPartyEntity;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicantAccountAtAGlanceMapperTest {
    private final ApplicantAccountAtAGlanceMapper mapper = new ApplicantAccountAtAGlanceMapperImpl();
    private final JsonMapper json = JsonMapper.builder().build();

    @Test
    void preservesDistinctIdsAndVersionAndOnlyMapsSummaryFields() {
        var response = mapper.toResponse(account(), 301L, 201L, "R201", party(), true, true,
            LocalDate.of(2026, 6, 15));
        assertThat(response).isNotNull();
        assertThat(response.getRespondentAccountId()).isEqualTo("201");
        assertThat(response.getRespondentAccountNumber()).isEqualTo("R201");
        assertThat(response.getVersion()).isEqualTo(7L);
        var tree = json.readTree(json.writeValueAsBytes(response));
        assertThat(tree.at("/applicant_account_party/applicant_account_id").asString()).isEqualTo("101");
        assertThat(tree.at("/applicant_account_party/applicant_account_party_id").asString()).isEqualTo("301");
        assertThat(tree.at("/applicant_account_party/party_id").asString()).isEqualTo("401");
        assertThat(tree.path("respondent_individual_details").propertyNames())
            .containsExactlyInAnyOrder("forenames", "surname", "restrict_personal_information");
        assertThat(tree.path("applicant_account_party").propertyNames()).containsExactlyInAnyOrder(
            "applicant_account_id", "applicant_account_party_id", "party_id", "account_number",
            "applicant_party_type", "party_details", "address");
        assertThat(tree.at("/applicant_account_party/party_details/individual_details").propertyNames())
            .containsExactlyInAnyOrder("forenames", "surname", "restrict_personal_information", "date_of_birth", "age");
        assertThat(json.writeValueAsString(response)).doesNotContain("SYNTHETIC_PRIVATE");
    }

    @Test
    void mapsOrganisationWithoutIndividualOrForeignAuthorityFields() {
        var source = account().toBuilder().party(party().toBuilder().organisation(true)
            .organisationName("Synthetic organisation").build()).build();
        var tree = json.readTree(json.writeValueAsBytes(mapper.toResponse(source, 301L, 201L, "R201",
            party(), false, null, LocalDate.of(2026, 6, 15))));
        assertThat(tree.has("payout_status")).isFalse();
        assertThat(tree.at("/applicant_account_party/party_details/organisation_details").propertyNames())
            .containsExactly("organisation_name");
        assertThat(tree.at("/applicant_account_party/party_details").has("individual_details")).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"true,BACS payments", "false,Cheque payments", ",Cheque payments"})
    void derivesPaymentDefaults(Boolean selection, String expected) {
        var response = mapper.toResponse(account(), 301L, 201L, "R201", party(), true, selection,
            LocalDate.of(2026, 6, 15));
        var payout = json.readTree(json.writeValueAsBytes(response)).path("payout_status");
        assertThat(payout.path("payment_method").asString()).isEqualTo(expected);
        assertThat(payout.path("payment_hold").asBoolean()).isFalse();
        var nonCreditor = mapper.toResponse(account(), 301L, 201L, "R201", party(), false, selection,
            LocalDate.of(2026, 6, 15));
        assertThat(json.readTree(json.writeValueAsBytes(nonCreditor)).has("payout_status")).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"1990-06-15,2026-06-14,35", "1990-06-15,2026-06-15,36", "1990-06-15,2026-06-16,36",
        "2000-02-29,2025-02-28,24", "2000-02-29,2025-03-01,25", "2000-02-29,2024-02-29,24"})
    void calculatesCompletedYearAge(LocalDate birth, LocalDate today, String expected) {
        var source = account().toBuilder().party(party().toBuilder().birthDate(birth).build()).build();
        var tree = json.readTree(json.writeValueAsBytes(mapper.toResponse(source, 301L, 201L, "R201",
            party(), false, false, today)));
        assertThat(tree.at("/applicant_account_party/party_details/individual_details/age").asString())
            .isEqualTo(expected);
    }

    @Test
    void omitsAgeWithoutDobAndNormalizesNullableFlagsWithoutMutatingSource() {
        var person = party().toBuilder().birthDate(null).organisation(null).restrictPersonalInformation(null).build();
        var source = account().toBuilder().party(person).build();
        var tree = json.readTree(json.writeValueAsBytes(mapper.toResponse(source, 301L, 201L, "R201",
            person, false, false, LocalDate.of(2026, 6, 15))));
        var individual = tree.at("/applicant_account_party/party_details/individual_details");
        assertThat(individual.has("age")).isFalse();
        assertThat(individual.has("date_of_birth")).isFalse();
        assertThat(individual.path("restrict_personal_information").asBoolean()).isFalse();
        assertThat(person.getRestrictPersonalInformation()).isNull();
        assertThat(person.getRestrictionReason()).isEqualTo("SYNTHETIC_PRIVATE");
    }

    @Test
    void rejectsFutureStoredDateOfBirth() {
        var source = account().toBuilder().party(party().toBuilder()
            .birthDate(LocalDate.of(2027, 1, 1)).build()).build();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> mapper.toResponse(source, 301L, 201L,
            "R201", party(), false, false, LocalDate.of(2026, 6, 15)))
            .isInstanceOf(IllegalStateException.class);
    }

    private static ApplicantCreditorEntity account() {
        return ApplicantCreditorEntity.builder().id(101L).accountNumber("A101").versionNumber(7L)
            .party(party()).bankAccountName("SYNTHETIC_PRIVATE").nonUkBankDetail("SYNTHETIC_PRIVATE").build();
    }

    private static ApplicantPartyEntity party() {
        return ApplicantPartyEntity.builder().id(401L).organisation(false).forenames("Synthetic")
            .surname("Applicant").birthDate(LocalDate.of(1990, 6, 15)).addressLine1("Synthetic address")
            .countryId(1L).restrictPersonalInformation(true).restrictionReason("SYNTHETIC_PRIVATE")
            .foreignAuthorityReference("SYNTHETIC_PRIVATE").email1("SYNTHETIC_PRIVATE").build();
    }
}
