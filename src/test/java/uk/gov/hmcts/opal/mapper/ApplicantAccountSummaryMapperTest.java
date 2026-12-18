package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.dto.ApplicantAccountSummaryData;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicantAccountSummaryMapperTest {
    private final ApplicantAccountSummaryMapper mapper = Mappers.getMapper(ApplicantAccountSummaryMapper.class);
    private final JsonMapper json = JsonMapper.builder().build();
    private final Clock clock = Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC);

    @Test
    void mapsOnlyApprovedFieldsWithDistinctIdentifiersAndPayout() throws IOException {
        JsonNode value = serialized(data(), clock);
        assertThat(value.path("respondent_account_id").asString()).isEqualTo("101");
        assertThat(value.path("respondent_account_number").asString()).isEqualTo("SYNTH-R");
        assertThat(value.at("/applicant_account_party/applicant_account_party_id").asString()).isEqualTo("2");
        assertThat(value.at("/applicant_account_party/party_id").asString()).isEqualTo("4");
        assertThat(value.at("/applicant_account_party/party_details/organisation").asBoolean()).isFalse();
        assertThat(value.at("/applicant_account_party/party_details/individual_details/age").asString())
            .isEqualTo("26");
        assertThat(value.at("/payout_status/payment_method").asString()).isEqualTo("BACS payments");
        assertThat(value.at("/payout_status/payment_hold").asBoolean()).isFalse();
        assertThat(value.at("/respondent_individual_details").size()).isEqualTo(3);
        assertThat(value.toString()).doesNotContain("bank_account", "contact_details", "third_party", "aliases",
            "restriction_reason", "foreign_authority_reference");
    }

    @Test
    void surnameOnlyApplicantOmitsForenamesAndPreservesRespondentForenames() throws IOException {
        JsonNode value = serialized(data().toBuilder().forenames(null).build(), clock);
        JsonNode applicant = value.at("/applicant_account_party/party_details/individual_details");
        assertThat(applicant.has("forenames")).isFalse();
        assertThat(applicant.path("surname").asString()).isEqualTo("Applicant");
        assertThat(value.at("/respondent_individual_details/forenames").asString()).isEqualTo("Synthetic");
    }

    @Test
    void surnameOnlyRespondentOmitsForenamesAndPreservesApplicantForenames() throws IOException {
        JsonNode value = serialized(data().toBuilder().respondentForenames(null).build(), clock);
        JsonNode respondent = value.at("/respondent_individual_details");
        assertThat(respondent.has("forenames")).isFalse();
        assertThat(respondent.path("surname").asString()).isEqualTo("Respondent");
        assertThat(value.at("/applicant_account_party/party_details/individual_details/forenames").asString())
            .isEqualTo("Synthetic");
    }

    @Test
    void organisationAndNonCreditorOmitInapplicableObjects() throws IOException {
        JsonNode value = serialized(data().toBuilder().organisation(true).organisationName("Synthetic organisation")
            .isCreditor(false).build(), clock);
        assertThat(value.at("/applicant_account_party/party_details").has("individual_details")).isFalse();
        assertThat(value.at("/applicant_account_party/party_details/organisation_details").size()).isEqualTo(1);
        assertThat(value.has("payout_status")).isFalse();
    }

    @Test
    void missingDobOmitsAgeAndFalseBacsReturnsCheque() throws IOException {
        JsonNode value = serialized(data().toBuilder().birthDate(null).payByBacs(false).build(), clock);
        assertThat(value.at("/applicant_account_party/party_details/individual_details").has("age")).isFalse();
        assertThat(value.at("/applicant_account_party/party_details/individual_details").has("date_of_birth"))
            .isFalse();
        assertThat(value.at("/payout_status/payment_method").asString()).isEqualTo("Cheque payments");
    }

    @Test
    void completedYearsRespectBirthdaysAndLeapBoundaries() throws IOException {
        String[][] cases = {{"2000-12-17", "2026-12-16", "25"}, {"2000-12-17", "2026-12-17", "26"},
            {"2000-12-17", "2026-12-18", "26"}, {"2004-02-29", "2025-02-28", "20"},
            {"2004-02-29", "2025-03-01", "21"}};
        for (String[] example : cases) {
            Clock at = Clock.fixed(Instant.parse(example[1] + "T12:00:00Z"), ZoneOffset.UTC);
            JsonNode value = serialized(data().toBuilder().birthDate(LocalDate.parse(example[0])).build(), at);
            assertThat(value.at("/applicant_account_party/party_details/individual_details/age").asString())
                .isEqualTo(example[2]);
        }
    }

    private JsonNode serialized(ApplicantAccountSummaryData data, Clock at) throws IOException {
        var response = mapper.toResponse(data, at);
        byte[] bytes = json.writeValueAsBytes(response);
        new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml")).validate("ApplicantAccountAtAGlanceGetResponse", bytes);
        return json.readTree(bytes);
    }

    private static ApplicantAccountSummaryData data() {
        return ApplicantAccountSummaryData.builder().applicantAccountId(3L).applicantAccountPartyId(2L)
            .partyId(4L).accountNumber("SYNTH-A").versionNumber(7L).payByBacs(true).isCreditor(true)
            .forenames("Synthetic").surname("Applicant").birthDate(LocalDate.of(2000, 12, 17))
            .restrictPersonalInformation(false).addressLine1("Synthetic address").countryId(1L)
            .respondentAccountId(101L).respondentAccountNumber("SYNTH-R").respondentPartyId(5L)
            .respondentForenames("Synthetic").respondentSurname("Respondent")
            .respondentRestrictPersonalInformation(false).build();
    }
}
