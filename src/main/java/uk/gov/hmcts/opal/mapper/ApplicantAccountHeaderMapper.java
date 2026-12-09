package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderOrganisationDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderPartyDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderStatusReference;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderSummaryResponse;

@Mapper(componentModel = "spring")
public interface ApplicantAccountHeaderMapper {
    ApplicantAccountHeaderIndividualDetails individual(ApplicantAccountHeaderData row);

    ApplicantAccountHeaderOrganisationDetails organisation(ApplicantAccountHeaderData row);

    default ApplicantAccountHeaderSummaryResponse toResponse(ApplicantAccountHeaderData row) {
        boolean isOrganisation = Boolean.TRUE.equals(row.organisation());
        var party = new ApplicantAccountHeaderPartyDetails().organisation(isOrganisation);
        if (isOrganisation) {
            party.setOrganisationDetails(organisation(row));
        } else {
            party.setIndividualDetails(individual(row));
        }
        String statusName = switch (row.respondentStatus()) {
            case "L" -> "Live";
            case "C" -> "Completed";
            default -> throw new IllegalStateException("Invalid stored Respondent status");
        };
        var status = new ApplicantAccountHeaderStatusReference()
            .accountStatusCode(ApplicantAccountHeaderStatusReference.AccountStatusCodeEnum.fromValue(
                row.respondentStatus()))
            .accountStatusDisplayName(ApplicantAccountHeaderStatusReference.AccountStatusDisplayNameEnum.fromValue(
                statusName));
        var response = new ApplicantAccountHeaderSummaryResponse()
            .applicantAccountId(row.applicantAccountId().toString())
            .respondentAccountId(row.respondentAccountId().toString())
            .applicantAccountPartyId(row.relationshipId().toString()).partyId(row.partyId().toString())
            .accountNumber(row.accountNumber()).businessUnitId(row.businessUnitId()).version(row.version())
            .partyDetails(party).accountStatusReference(status).isCreditor(row.creditor())
            .hasOutstandingCaseHearing(false);
        if (row.creditor()) {
            response.setAwaitingPayout(row.awaitingPayout());
            response.setPaymentHold(row.holdPayout());
        }
        return response;
    }
}
