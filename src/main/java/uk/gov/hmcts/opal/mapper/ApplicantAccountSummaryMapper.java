package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.dto.ApplicantAccountSummaryData;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAddress;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceGetResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountPayoutStatus;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountRespondentSummaryIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountSummaryAccountParty;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountSummaryIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountSummaryOrganisationDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountSummaryPartyDetails;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;

/** Operation-owned summary mapping; the full Applicant details models are intentionally not reused. */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ApplicantAccountSummaryMapper {
    @Mapping(target = "applicantAccountParty", expression = "java(applicant(data, clock))")
    @Mapping(target = "respondentIndividualDetails", expression = "java(respondent(data))")
    @Mapping(target = "payoutStatus", expression = "java(payout(data))")
    ApplicantAccountAtAGlanceGetResponse toResponse(ApplicantAccountSummaryData data, @Context Clock clock);

    default ApplicantAccountSummaryAccountParty applicant(ApplicantAccountSummaryData data, @Context Clock clock) {
        var party = new ApplicantAccountSummaryPartyDetails().partyId(text(data.partyId()))
            .organisation(Boolean.TRUE.equals(data.organisation()));
        if (Boolean.TRUE.equals(data.organisation())) {
            party.organisationDetails(new ApplicantAccountSummaryOrganisationDetails()
                .organisationName(data.organisationName()));
        } else {
            var individual = new ApplicantAccountSummaryIndividualDetails().title(data.title())
                .forenames(data.forenames()).surname(data.surname())
                .restrictPersonalInformation(data.restrictPersonalInformation());
            if (data.birthDate() != null) {
                LocalDate today = LocalDate.now(clock);
                if (data.birthDate().isAfter(today)) {
                    throw new IllegalStateException("Invalid Applicant date of birth");
                }
                individual.dateOfBirth(data.birthDate())
                    .age(Integer.toString(Period.between(data.birthDate(), today).getYears()));
            }
            party.individualDetails(individual);
        }
        var address = new ApplicantAccountAddress().addressLine1(data.addressLine1())
            .addressLine2(data.addressLine2()).addressLine3(data.addressLine3()).addressLine4(data.addressLine4())
            .addressLine5(data.addressLine5()).postcode(data.postcode()).country(text(data.countryId()));
        return new ApplicantAccountSummaryAccountParty().applicantAccountId(text(data.applicantAccountId()))
            .applicantAccountPartyId(text(data.applicantAccountPartyId())).partyId(text(data.partyId()))
            .applicantAccountNumber(data.accountNumber())
            .applicantPartyType(ApplicantAccountSummaryAccountParty.ApplicantPartyTypeEnum.APPLICANT)
            .partyDetails(party).address(address);
    }

    default ApplicantAccountRespondentSummaryIndividualDetails respondent(ApplicantAccountSummaryData data) {
        return new ApplicantAccountRespondentSummaryIndividualDetails().title(data.respondentTitle())
            .forenames(data.respondentForenames()).surname(data.respondentSurname())
            .restrictPersonalInformation(data.respondentRestrictPersonalInformation());
    }

    default ApplicantAccountPayoutStatus payout(ApplicantAccountSummaryData data) {
        if (!Boolean.TRUE.equals(data.isCreditor())) {
            return null;
        }
        return new ApplicantAccountPayoutStatus().paymentHold(false).paymentMethod(Boolean.TRUE.equals(data.payByBacs())
            ? ApplicantAccountPayoutStatus.PaymentMethodEnum.BACS_PAYMENTS
            : ApplicantAccountPayoutStatus.PaymentMethodEnum.CHEQUE_PAYMENTS);
    }

    default String text(Long value) {
        return value == null ? null : value.toString();
    }
}
