package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceAddress;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceIndividualDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceOrganisationDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlancePartyDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlancePayoutStatus;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceRespondentIndividual;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountAtAGlanceProjection;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public abstract class MinorCreditorAccountAtAGlanceMapper {

    // Decimal-string IDs preserve BIGINT precision when the browser parses the response.
    @Mapping(target = "partyDetails", source = ".", qualifiedByName = "partyDetails")
    @Mapping(target = "addressDetails", source = ".", qualifiedByName = "address")
    @Mapping(target = "payoutStatus", source = ".", qualifiedByName = "payout")
    @Mapping(target = "respondentIndividualDetails",
        expression = "java(row.getRespondentAccountId() == null ? null : respondent(row))")
    public abstract MinorCreditorAccountAtAGlanceResponse toResponse(MinorCreditorAccountAtAGlanceProjection row);

    @Named("partyDetails")
    @Mapping(target = "organisation", expression = "java(Boolean.TRUE.equals(row.getOrganisation()))")
    @Mapping(target = "individualDetails",
        expression = "java(Boolean.TRUE.equals(row.getOrganisation()) ? null : individual(row))")
    @Mapping(target = "organisationDetails",
        expression = "java(Boolean.TRUE.equals(row.getOrganisation()) ? organisation(row) : null)")
    protected abstract MinorCreditorAccountAtAGlancePartyDetails partyDetails(
        MinorCreditorAccountAtAGlanceProjection row);

    protected abstract MinorCreditorAccountAtAGlanceIndividualDetails individual(
        MinorCreditorAccountAtAGlanceProjection row);

    protected abstract MinorCreditorAccountAtAGlanceOrganisationDetails organisation(
        MinorCreditorAccountAtAGlanceProjection row);

    @Named("address")
    protected abstract MinorCreditorAccountAtAGlanceAddress address(MinorCreditorAccountAtAGlanceProjection row);

    // A missing link omits the whole group; present but incomplete data remains visible to schema validation.
    @Mapping(target = "title", source = "respondentTitle")
    @Mapping(target = "forenames", source = "respondentForenames")
    @Mapping(target = "surname", source = "respondentSurname")
    @Mapping(target = "restrictPersonalInformation", source = "respondentRestrictPersonalInformation")
    protected abstract MinorCreditorAccountAtAGlanceRespondentIndividual respondent(
        MinorCreditorAccountAtAGlanceProjection row);

    @Named("payout")
    @Mapping(target = "paymentMethod", source = "payByBacs", qualifiedByName = "paymentMethod")
    // This summary's hold is a fixed default, independently of the Header's stored hold.
    @Mapping(target = "paymentHold", constant = "false")
    protected abstract MinorCreditorAccountAtAGlancePayoutStatus payout(MinorCreditorAccountAtAGlanceProjection row);

    @Named("paymentMethod")
    protected MinorCreditorAccountAtAGlancePayoutStatus.PaymentMethodEnum paymentMethod(Boolean payByBacs) {
        return Boolean.TRUE.equals(payByBacs)
            ? MinorCreditorAccountAtAGlancePayoutStatus.PaymentMethodEnum.BACS_PAYMENTS
            : MinorCreditorAccountAtAGlancePayoutStatus.PaymentMethodEnum.CHEQUE_PAYMENTS;
    }
}
