package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountHeaderMapperTest {
    private final ApplicantAccountHeaderMapper mapper = Mappers.getMapper(ApplicantAccountHeaderMapper.class);

    @Test
    void individualCreditorPreservesIdentitiesMoneyAndStoredHold() {
        var result = mapper.toResponse(data());
        assertThat(result.getApplicantAccountId()).isEqualTo("3");
        assertThat(result.getRespondentAccountId()).isEqualTo("101");
        assertThat(result.getApplicantAccountPartyId()).isEqualTo("2");
        assertThat(result.getPartyId()).isEqualTo("4");
        assertThat(result.getAwaitingPayout()).isEqualByComparingTo("12.75");
        assertThat(result.getPaymentHold()).isTrue();
        assertThat(result.getHasOutstandingCaseHearing()).isFalse();
        assertThat(result.getAccountStatusReference().getAccountStatusDisplayName().getValue()).isEqualTo("Live");
    }

    @Test
    void organisationNonCreditorOmitsNamesTitleAndPayout() {
        var result = mapper.toResponse(data().toBuilder().organisation(true).organisationName("Synthetic org")
            .isCreditor(false).accountStatus("C").build());
        var json = JsonMapper.builder().build().valueToTree(result);
        assertThat(json.has("awaiting_payout")).isFalse();
        assertThat(json.has("payment_hold")).isFalse();
        assertThat(json.at("/party_details/individual_details").isMissingNode()).isTrue();
        assertThat(json.at("/party_details/organisation_details/organisation_name").asText())
            .isEqualTo("Synthetic org");
        assertThat(result.getAccountStatusReference().getAccountStatusDisplayName().getValue()).isEqualTo("Completed");
    }

    @Test
    void nullOrganisationIsIndividualAndNullTitleIsAbsent() {
        var result = mapper.toResponse(data().toBuilder().organisation(null).build());
        var json = JsonMapper.builder().build().valueToTree(result);
        assertThat(json.at("/party_details/organisation").asBoolean()).isFalse();
        assertThat(json.at("/party_details/individual_details/title").isMissingNode()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "0.001"})
    void rejectsInvalidMoneyRatherThanRoundingOrClamping(String amount) {
        assertThatThrownBy(() -> mapper.toResponse(data().toBuilder().awaitingPayout(new BigDecimal(amount)).build()))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void rejectsUnknownStatus() {
        assertThatThrownBy(() -> mapper.toResponse(data().toBuilder().accountStatus("X").build()))
            .isInstanceOf(IllegalStateException.class);
    }

    private static ApplicantAccountHeaderData data() {
        return ApplicantAccountHeaderData.builder().accountExists(true).applicantAccountId(3L).respondentAccountId(101L)
            .applicantAccountPartyId(2L).partyId(4L).accountNumber("SYNTH-A").businessUnitId((short) 1)
            .versionNumber(7L).accountStatus("L").organisation(false).forenames("Synthetic").surname("Applicant")
            .isCreditor(true).awaitingPayout(new BigDecimal("12.75")).paymentHold(true).build();
    }
}
