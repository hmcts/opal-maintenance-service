package uk.gov.hmcts.opal.service;

import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAddress;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAlias;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyContact;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyDetails;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyEmployment;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyThirdParty;

/** Prepares optional input consistently before replacement validation and change detection. */
@Component
public class RespondentAccountPartyRequestNormalizer {
    public RespondentAccountReplacePartyDetails normalise(RespondentAccountReplacePartyDetails requested) {
        var person = requested.getIndividualDetails();
        var individual = new RespondentAccountReplacePartyIndividual()
            .title(optional(person.getTitle())).forenames(person.getForenames()).surname(person.getSurname())
            .dateOfBirth(person.getDateOfBirth()).nationalInsuranceNumber(optional(person.getNationalInsuranceNumber()))
            .otherPersonalInformation(optional(person.getOtherPersonalInformation()))
            .restrictPersonalInformation(person.getRestrictPersonalInformation())
            .restrictionReason(optional(person.getRestrictionReason()))
            .aliases(person.getAliases().stream().map(alias -> new RespondentAccountReplacePartyAlias()
                .aliasId(alias.getAliasId()).sequenceNumber(alias.getSequenceNumber())
                .forenames(alias.getForenames()).surname(alias.getSurname())).toList());
        return new RespondentAccountReplacePartyDetails().partyId(requested.getPartyId()).individualDetails(individual)
            .addressDetails(normaliseAddress(requested.getAddressDetails()))
            .contactDetails(normaliseContact(value(requested.getContactDetails())))
            .employmentDetails(normaliseEmployment(value(requested.getEmploymentDetails())))
            .thirdPartyDetails(normaliseThirdParty(value(requested.getThirdPartyDetails())));
    }

    private RespondentAccountReplacePartyAddress normaliseAddress(RespondentAccountReplacePartyAddress address) {
        return new RespondentAccountReplacePartyAddress().addressLine1(address.getAddressLine1())
            .addressLine2(optional(value(address.getAddressLine2())))
            .addressLine3(optional(value(address.getAddressLine3())))
            .addressLine4(optional(value(address.getAddressLine4())))
            .addressLine5(optional(value(address.getAddressLine5())))
            .postcode(optional(value(address.getPostcode()))).countryId(address.getCountryId());
    }

    private RespondentAccountReplacePartyContact normaliseContact(RespondentAccountReplacePartyContact contact) {
        return contact == null ? null : new RespondentAccountReplacePartyContact()
            .primaryEmailAddress(optional(value(contact.getPrimaryEmailAddress())))
            .secondaryEmailAddress(optional(value(contact.getSecondaryEmailAddress())))
            .mainTelephoneNumber(optional(value(contact.getMainTelephoneNumber())))
            .otherTelephoneNumber(optional(value(contact.getOtherTelephoneNumber())));
    }

    private RespondentAccountReplacePartyEmployment normaliseEmployment(RespondentAccountReplacePartyEmployment job) {
        return job == null ? null : new RespondentAccountReplacePartyEmployment().employerName(job.getEmployerName())
            .employerAddress(normaliseAddress(job.getEmployerAddress()))
            .employeeReference(optional(value(job.getEmployeeReference())))
            .employerEmailAddress(optional(value(job.getEmployerEmailAddress())))
            .employerTelephoneNumber(optional(value(job.getEmployerTelephoneNumber())));
    }

    private RespondentAccountReplacePartyThirdParty normaliseThirdParty(RespondentAccountReplacePartyThirdParty third) {
        return third == null ? null : new RespondentAccountReplacePartyThirdParty().name(third.getName())
            .relationship(third.getRelationship()).reference(optional(value(third.getReference())))
            .address(normaliseAddress(third.getAddress()));
    }


    private static <T> T value(JsonNullable<T> wrapper) {
        return wrapper == null ? null : wrapper.orElse(null);
    }

    private static String optional(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
