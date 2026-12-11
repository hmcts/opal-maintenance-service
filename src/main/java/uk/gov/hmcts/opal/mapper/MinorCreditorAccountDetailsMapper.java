package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.dto.MinorCreditorAccountBankDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsAddress;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsBankAccount;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsIndividual;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsOrganisation;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsParty;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsPartyDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsResponse;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsProjection;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public abstract class MinorCreditorAccountDetailsMapper {

    /** Maps the database representation and already selected banking directly to the serialisable response. */
    @Mapping(target = "creditorAccountId", source = "row.creditorAccountId")
    @Mapping(target = "versionNumber", source = "row.versionNumber")
    @Mapping(target = "minorCreditorAccountParty", expression = "java(party(row, banking))")
    public abstract MinorCreditorAccountDetailsResponse toResponse(
        MinorCreditorAccountDetailsProjection row, MinorCreditorAccountBankDetails banking);

    @Mapping(target = "minorCreditorPartyId", source = "row.partyId")
    @Mapping(target = "minorCreditorPartyType", constant = "MINOR_CREDITOR")
    @Mapping(target = "partyDetails", expression = "java(partyDetails(row))")
    @Mapping(target = "addressDetails", expression = "java(address(row))")
    @Mapping(target = "bankAccountDetails", source = "banking")
    protected abstract MinorCreditorAccountDetailsParty party(
        MinorCreditorAccountDetailsProjection row, MinorCreditorAccountBankDetails banking);

    @Mapping(target = "organisation", expression = "java(Boolean.TRUE.equals(row.getOrganisation()))")
    @Mapping(target = "individualDetails",
        expression = "java(Boolean.TRUE.equals(row.getOrganisation()) ? null : individual(row))")
    @Mapping(target = "organisationDetails",
        expression = "java(Boolean.TRUE.equals(row.getOrganisation()) ? organisation(row) : null)")
    protected abstract MinorCreditorAccountDetailsPartyDetails partyDetails(MinorCreditorAccountDetailsProjection row);

    protected abstract MinorCreditorAccountDetailsIndividual individual(MinorCreditorAccountDetailsProjection row);

    protected abstract MinorCreditorAccountDetailsOrganisation organisation(MinorCreditorAccountDetailsProjection row);

    protected abstract MinorCreditorAccountDetailsAddress address(MinorCreditorAccountDetailsProjection row);

    @Mapping(target = "bankAccountType", source = "type")
    @Mapping(target = "ukBankDetails", source = "uk")
    @Mapping(target = "nonUkBankDetails", source = "nonUk")
    protected abstract MinorCreditorAccountDetailsBankAccount banking(MinorCreditorAccountBankDetails banking);
}
