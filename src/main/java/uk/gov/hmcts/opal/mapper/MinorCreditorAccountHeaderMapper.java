package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderBusinessUnit;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderIndividualDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderOrganisationDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderPartyDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderResponse;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountHeaderProjection;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public abstract class MinorCreditorAccountHeaderMapper {

    // Decimal-string IDs preserve BIGINT precision when the browser parses the response.
    @Mapping(target = "accountType", constant = "MINOR_CREDITOR")
    @Mapping(target = "businessUnit", source = ".", qualifiedByName = "businessUnit")
    @Mapping(target = "partyDetails", source = ".", qualifiedByName = "partyDetails")
    public abstract MinorCreditorAccountHeaderResponse toResponse(MinorCreditorAccountHeaderProjection row);

    @Named("businessUnit")
    protected abstract MinorCreditorAccountHeaderBusinessUnit businessUnit(MinorCreditorAccountHeaderProjection row);

    @Named("partyDetails")
    @Mapping(target = "organisation", expression = "java(Boolean.TRUE.equals(row.getOrganisation()))")
    @Mapping(target = "individualDetails",
        expression = "java(Boolean.TRUE.equals(row.getOrganisation()) ? null : individual(row))")
    @Mapping(target = "organisationDetails",
        expression = "java(Boolean.TRUE.equals(row.getOrganisation()) ? organisation(row) : null)")
    protected abstract MinorCreditorAccountHeaderPartyDetails partyDetails(MinorCreditorAccountHeaderProjection row);

    protected abstract MinorCreditorAccountHeaderIndividualDetails individual(MinorCreditorAccountHeaderProjection row);

    protected abstract MinorCreditorAccountHeaderOrganisationDetails organisation(
        MinorCreditorAccountHeaderProjection row);
}
