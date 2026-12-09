package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantPartyEntity;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAddress;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceAccountParty;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceOrganisationDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlancePartyDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceRespondentIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountPayoutStatus;

import java.time.LocalDate;
import java.time.Period;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ApplicantAccountAtAGlanceMapper {
    ApplicantAccountAddress address(ApplicantPartyEntity party);

    @Mapping(target = "dateOfBirth", source = "birthDate")
    @Mapping(target = "age", ignore = true)
    @Mapping(target = "restrictPersonalInformation",
        expression = "java(Boolean.TRUE.equals(party.getRestrictPersonalInformation()))")
    ApplicantAccountAtAGlanceIndividualDetails individual(ApplicantPartyEntity party);

    @Mapping(target = "restrictPersonalInformation",
        expression = "java(Boolean.TRUE.equals(party.getRestrictPersonalInformation()))")
    ApplicantAccountAtAGlanceRespondentIndividualDetails respondent(ApplicantPartyEntity party);

    ApplicantAccountAtAGlanceOrganisationDetails organisation(ApplicantPartyEntity party);

    default ApplicantAccountAtAGlanceResponse toResponse(ApplicantCreditorEntity account, Long relationshipId,
        Long respondentAccountId, String respondentAccountNumber, ApplicantPartyEntity respondent,
        boolean creditor, Boolean payByBacs, LocalDate today) {
        var person = account.getParty();
        boolean organisation = Boolean.TRUE.equals(person.getOrganisation());
        var details = new ApplicantAccountAtAGlancePartyDetails().organisation(organisation);
        if (organisation) {
            details.setOrganisationDetails(organisation(person));
        } else {
            var individual = individual(person);
            if (person.getBirthDate() != null) {
                if (person.getBirthDate().isAfter(today)) {
                    throw new IllegalStateException("Invalid stored Applicant birth date");
                }
                individual.setAge(Integer.toString(Period.between(person.getBirthDate(), today).getYears()));
            }
            details.setIndividualDetails(individual);
        }
        var applicant = new ApplicantAccountAtAGlanceAccountParty()
            .applicantAccountId(account.getId().toString()).applicantAccountPartyId(relationshipId.toString())
            .partyId(person.getId().toString()).accountNumber(account.getAccountNumber())
            .applicantPartyType(ApplicantAccountAtAGlanceAccountParty.ApplicantPartyTypeEnum.APPLICANT)
            .partyDetails(details).address(address(person));
        var response = new ApplicantAccountAtAGlanceResponse().respondentAccountId(respondentAccountId.toString())
            .respondentAccountNumber(respondentAccountNumber).applicantAccountParty(applicant)
            .respondentIndividualDetails(respondent(respondent)).isCreditor(creditor)
            .version(account.getVersionNumber());
        if (creditor) {
            response.setPayoutStatus(new ApplicantAccountPayoutStatus().paymentHold(false)
                .paymentMethod(ApplicantAccountPayoutStatus.PaymentMethodEnum.fromValue(
                    Boolean.TRUE.equals(payByBacs) ? "BACS payments" : "Cheque payments")));
        }
        return response;
    }
}
