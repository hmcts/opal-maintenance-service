package uk.gov.hmcts.opal.mapper;

import org.mapstruct.BeanMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.ReportingPolicy;
import org.openapitools.jackson.nullable.JsonNullable;
import uk.gov.hmcts.opal.entity.AliasEntity;
import uk.gov.hmcts.opal.entity.DebtorDetailEntity;
import uk.gov.hmcts.opal.entity.PartyEntity;
import uk.gov.hmcts.opal.entity.ThirdPartyContactEntity;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAddress;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAlias;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyContact;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyDetails;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyEmployment;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyThirdParty;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public abstract class RespondentAccountPartyReplacementMapper {

    public void replaceParty(RespondentAccountReplacePartyDetails requested, @MappingTarget PartyEntity target) {
        var contact = value(requested.getContactDetails());
        replacePartyFields(requested.getIndividualDetails(), requested.getAddressDetails(),
            contact == null ? new RespondentAccountReplacePartyContact() : contact, target);
    }

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "title", source = "individual.title")
    @Mapping(target = "forenames", source = "individual.forenames")
    @Mapping(target = "surname", source = "individual.surname")
    @Mapping(target = "dateOfBirth", source = "individual.dateOfBirth")
    @Mapping(target = "nationalInsuranceNumber", source = "individual.nationalInsuranceNumber")
    @Mapping(target = "restrictPersonalInformation", source = "individual.restrictPersonalInformation")
    @Mapping(target = "restrictionReason", source = "individual.restrictionReason")
    @Mapping(target = "addressLine1", source = "address.addressLine1")
    @Mapping(target = "addressLine2", source = "address.addressLine2")
    @Mapping(target = "addressLine3", source = "address.addressLine3")
    @Mapping(target = "addressLine4", source = "address.addressLine4")
    @Mapping(target = "addressLine5", source = "address.addressLine5")
    @Mapping(target = "postcode", source = "address.postcode")
    @Mapping(target = "countryId", source = "address.countryId")
    @Mapping(target = "primaryEmailAddress", source = "contact.primaryEmailAddress")
    @Mapping(target = "secondaryEmailAddress", source = "contact.secondaryEmailAddress")
    @Mapping(target = "mainTelephoneNumber", source = "contact.mainTelephoneNumber")
    @Mapping(target = "otherTelephoneNumber", source = "contact.otherTelephoneNumber")
    protected abstract void replacePartyFields(RespondentAccountReplacePartyIndividual individual,
                            RespondentAccountReplacePartyAddress address, RespondentAccountReplacePartyContact contact,
                            @MappingTarget PartyEntity target);

    public void replaceDebtor(RespondentAccountReplacePartyDetails requested,
                               @MappingTarget DebtorDetailEntity target) {
        var job = value(requested.getEmploymentDetails());
        replaceDebtorFields(job == null ? new RespondentAccountReplacePartyEmployment() : job,
            requested.getIndividualDetails().getOtherPersonalInformation(), target);
    }

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "employerName", source = "job.employerName")
    @Mapping(target = "employeeReference", source = "job.employeeReference")
    @Mapping(target = "employerEmailAddress", source = "job.employerEmailAddress")
    @Mapping(target = "employerTelephoneNumber", source = "job.employerTelephoneNumber")
    @Mapping(target = "employerAddressLine1", source = "job.employerAddress.addressLine1")
    @Mapping(target = "employerAddressLine2", source = "job.employerAddress.addressLine2")
    @Mapping(target = "employerAddressLine3", source = "job.employerAddress.addressLine3")
    @Mapping(target = "employerAddressLine4", source = "job.employerAddress.addressLine4")
    @Mapping(target = "employerAddressLine5", source = "job.employerAddress.addressLine5")
    @Mapping(target = "employerPostcode", source = "job.employerAddress.postcode")
    @Mapping(target = "employerCountryId", source = "job.employerAddress.countryId")
    @Mapping(target = "otherPersonalInformation", source = "otherPersonalInformation")
    protected abstract void replaceDebtorFields(RespondentAccountReplacePartyEmployment job,
                                                String otherPersonalInformation,
                             @MappingTarget DebtorDetailEntity target);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "nameOrganisation", source = "name")
    @Mapping(target = "relationship", source = "relationship")
    @Mapping(target = "reference", source = "reference")
    @Mapping(target = "addressLine1", source = "address.addressLine1")
    @Mapping(target = "addressLine2", source = "address.addressLine2")
    @Mapping(target = "addressLine3", source = "address.addressLine3")
    @Mapping(target = "addressLine4", source = "address.addressLine4")
    @Mapping(target = "addressLine5", source = "address.addressLine5")
    @Mapping(target = "postcode", source = "address.postcode")
    @Mapping(target = "countryId", source = "address.countryId")
    public abstract void replaceThirdParty(RespondentAccountReplacePartyThirdParty requested,
                           @MappingTarget ThirdPartyContactEntity target);

    @BeanMapping(ignoreByDefault = true)
    @Mapping(target = "sequenceNumber", source = "sequenceNumber")
    @Mapping(target = "forenames", source = "forenames")
    @Mapping(target = "surname", source = "surname")
    public abstract void replaceAlias(RespondentAccountReplacePartyAlias requested, @MappingTarget AliasEntity target);

    protected String unwrap(JsonNullable<String> wrapper) {
        return value(wrapper);
    }

    private static <T> T value(JsonNullable<T> wrapper) {
        return wrapper == null ? null : wrapper.orElse(null);
    }

}
