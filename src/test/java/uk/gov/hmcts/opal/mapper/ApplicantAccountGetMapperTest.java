package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantPartyEntity;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAccountParty;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountNonUkBankDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountOrganisationDetails;

import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ApplicantAccountGetMapperTest {

    private final ApplicantAccountGetMapper mapper = new ApplicantAccountGetMapperImpl();

    @Test
    void omitsAllBankFieldsWhenNotEntitledAndPreservesDistinctIdentities() {
        var response = mapper.toResponse(account(), 201L, 301L, List.of(), false,
            JsonMapper.builder().build(), LocalDate.of(2026, 11, 27));
        var applicant = response.getApplicantAccountParty();
        assertThat(response.getRespondentAccountId()).isEqualTo("201");
        assertThat(response.getVersion()).isEqualTo(7L);
        assertThat(applicant.getApplicantAccountId()).isEqualTo("101");
        assertThat(applicant.getApplicantAccountPartyId()).isEqualTo("301");
        assertThat(applicant.getPartyId()).isEqualTo("401");
        assertThat(applicant.getBankAccountType()).isNull();
        assertThat(applicant.getUkBankDetails()).isNull();
        assertThat(applicant.getNonUkBankDetails()).isNull();
        assertThat(applicant.getPartyDetails().getIndividualDetails()).isNotNull()
            .extracting(ApplicantAccountIndividualDetails::getSurname).isEqualTo("Synthetic");
    }

    @Test
    void selectsNonUkBankingBeforeStoredUkValues() {
        var account = account().toBuilder()
            .nonUkBankDetail("{\"account_name\":\"Synthetic holder\",\"payment_reference\":\"Synthetic ref\"}")
            .build();
        var applicant = mapper.toResponse(account, 201L, 301L, List.of(), true,
            JsonMapper.builder().build(), LocalDate.of(2026, 11, 27)).getApplicantAccountParty();
        assertThat(applicant.getBankAccountType()).isNotNull()
            .extracting(ApplicantAccountAccountParty.BankAccountTypeEnum::getValue).isEqualTo("Non-UK Bank");
        assertThat(applicant.getUkBankDetails()).isNull();
        assertThat(applicant.getNonUkBankDetails()).isNotNull()
            .extracting(ApplicantAccountNonUkBankDetails::getAccountName).isEqualTo("Synthetic holder");
    }

    @Test
    void returnsOnlyOrganisationDetailsForOrganisations() {
        var party = account().getParty().toBuilder().organisation(true)
            .organisationName("Synthetic organisation").foreignAuthorityReference("FA123").build();
        var applicant = mapper.toResponse(account().toBuilder().party(party).build(),
            201L, 301L, List.of(), true, JsonMapper.builder().build(), LocalDate.of(2026, 11, 27))
            .getApplicantAccountParty();
        assertThat(applicant.getPartyDetails().getIndividualDetails()).isNull();
        assertThat(applicant.getPartyDetails().getOrganisationDetails()).isNotNull()
            .extracting(ApplicantAccountOrganisationDetails::getForeignAuthorityReference).isEqualTo("FA123");
        assertThat(applicant.getAliases()).isNull();
        assertThat(applicant.getThirdPartyDetails()).isNull();
    }

    @Test
    void doesNotReturnAStaleRestrictionReasonWhenTheIndividualIsUnrestricted() {
        var party = account().getParty().toBuilder().restrictPersonalInformation(false)
            .restrictionReason("Synthetic stale reason").build();
        var individual = mapper.toResponse(account().toBuilder().party(party).build(),
            201L, 301L, List.of(), false, JsonMapper.builder().build(), LocalDate.of(2026, 11, 27))
            .getApplicantAccountParty().getPartyDetails().getIndividualDetails();
        assertThat(individual).isNotNull()
            .extracting(ApplicantAccountIndividualDetails::getRestrictionReason).isNull();
    }

    @Test
    void returnsCompletedYearsAsTheAccountObjectStringAge() {
        var individual = mapper.toResponse(account(), 201L, 301L, List.of(), false,
            JsonMapper.builder().build(), LocalDate.of(2026, 11, 27))
            .getApplicantAccountParty().getPartyDetails().getIndividualDetails();
        assertThat(individual).isNotNull()
            .extracting(ApplicantAccountIndividualDetails::getAge).isEqualTo("36");
    }

    private static ApplicantCreditorEntity account() {
        return ApplicantCreditorEntity.builder().id(101L).accountNumber("A101").versionNumber(7L)
            .bankAccountName("Synthetic holder").bankSortCode("112233").bankAccountNumber("12345678")
            .bankAccountReference("Synthetic ref")
            .party(ApplicantPartyEntity.builder().id(401L).organisation(false).surname("Synthetic")
                .birthDate(LocalDate.of(1990, 1, 1)).restrictPersonalInformation(false)
                .addressLine1("Synthetic address").countryId(1L).build()).build();
    }
}
