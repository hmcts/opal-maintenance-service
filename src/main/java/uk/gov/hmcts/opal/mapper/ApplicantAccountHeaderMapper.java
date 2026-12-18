package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderAccountStatusReference;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderOrganisationDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderPartyDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderSummaryResponse;

import java.math.BigDecimal;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ApplicantAccountHeaderMapper {
    @Mapping(target = "applicantAccountNumber", source = "accountNumber")
    @Mapping(target = "version", source = "versionNumber")
    @Mapping(target = "accountStatusReference", expression = "java(status(data.accountStatus()))")
    @Mapping(target = "partyDetails", expression = "java(party(data))")
    @Mapping(target = "hasOutstandingCaseHearing", constant = "false")
    @Mapping(target = "awaitingPayout", expression = "java(payout(data))")
    @Mapping(target = "paymentHold", expression = "java(Boolean.TRUE.equals(data.isCreditor())"
        + " ? data.paymentHold() : null)")
    ApplicantAccountHeaderSummaryResponse toResponse(ApplicantAccountHeaderData data);

    default ApplicantAccountHeaderPartyDetails party(ApplicantAccountHeaderData data) {
        var party = new ApplicantAccountHeaderPartyDetails().organisation(Boolean.TRUE.equals(data.organisation()));
        if (Boolean.TRUE.equals(data.organisation())) {
            return party.organisationDetails(new ApplicantAccountHeaderOrganisationDetails()
                .organisationName(data.organisationName()));
        }
        return party.individualDetails(new ApplicantAccountHeaderIndividualDetails().title(data.title())
            .forenames(data.forenames()).surname(data.surname()));
    }

    default ApplicantAccountHeaderAccountStatusReference status(String code) {
        var result = new ApplicantAccountHeaderAccountStatusReference();
        if ("L".equals(code)) {
            return result.accountStatusCode(ApplicantAccountHeaderAccountStatusReference.AccountStatusCodeEnum.L)
                .accountStatusDisplayName(
                    ApplicantAccountHeaderAccountStatusReference.AccountStatusDisplayNameEnum.LIVE);
        }
        if ("C".equals(code)) {
            return result.accountStatusCode(ApplicantAccountHeaderAccountStatusReference.AccountStatusCodeEnum.C)
                .accountStatusDisplayName(
                    ApplicantAccountHeaderAccountStatusReference.AccountStatusDisplayNameEnum.COMPLETED);
        }
        throw new IllegalStateException("Invalid Applicant header status");
    }

    default BigDecimal payout(ApplicantAccountHeaderData data) {
        if (!Boolean.TRUE.equals(data.isCreditor())) {
            return null;
        }
        BigDecimal amount = data.awaitingPayout();
        if (amount == null || amount.signum() < 0 || amount.stripTrailingZeros().scale() > 2) {
            throw new IllegalStateException("Invalid Applicant header payout");
        }
        return amount;
    }
}
