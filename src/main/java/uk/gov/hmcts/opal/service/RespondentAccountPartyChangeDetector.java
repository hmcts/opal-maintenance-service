package uk.gov.hmcts.opal.service;

import org.springframework.stereotype.Component;
import org.openapitools.jackson.nullable.JsonNullable;
import uk.gov.hmcts.opal.dto.RespondentAccountPartyChanges;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAddress;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyDetails;

import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;


@Component
public class RespondentAccountPartyChangeDetector {
    public RespondentAccountPartyChanges compare(RespondentAccountPartyWriteState before,
                                                 RespondentAccountReplacePartyDetails requested) {
        var stored = before.details();
        var individual = requested.getIndividualDetails();
        var contact = value(requested.getContactDetails());
        var job = value(requested.getEmploymentDetails());
        var third = value(requested.getThirdPartyDetails());
        boolean partyChanged = !fields(stored.getTitle(), stored.getForenames(), stored.getSurname(),
            stored.getDateOfBirth(), stored.getNationalInsuranceNumber(), stored.getRestrictPersonalInformation(),
            stored.getRestrictionReason(), stored.getPrimaryEmailAddress(), stored.getSecondaryEmailAddress(),
            stored.getMainTelephoneNumber(), stored.getOtherTelephoneNumber()).equals(fields(individual.getTitle(),
            individual.getForenames(), individual.getSurname(), individual.getDateOfBirth(),
            individual.getNationalInsuranceNumber(), individual.getRestrictPersonalInformation(),
            individual.getRestrictionReason(), contact == null ? null : value(contact.getPrimaryEmailAddress()),
            contact == null ? null : value(contact.getSecondaryEmailAddress()),
            contact == null ? null : value(contact.getMainTelephoneNumber()),
            contact == null ? null : value(contact.getOtherTelephoneNumber())))
            || !fields(stored.getAddressLine1(), stored.getAddressLine2(), stored.getAddressLine3(),
                stored.getAddressLine4(), stored.getAddressLine5(), stored.getPostcode(), stored.getCountryId())
                .equals(address(requested.getAddressDetails()));
        var aliases = individual.getAliases().stream().map(alias -> new AliasValues(
            alias.getAliasId() == null ? null : Long.valueOf(alias.getAliasId()), alias.getSequenceNumber(),
            alias.getForenames(), alias.getSurname()))
            .sorted(Comparator.comparing(AliasValues::sequenceNumber))
            .toList();
        boolean aliasesChanged = !before.aliases().stream()
            .map(alias -> new AliasValues(alias.getAliasId(), alias.getAliasSequenceNumber(),
                alias.getAliasForenames(), alias.getAliasSurname()))
            .sorted(Comparator.comparing(AliasValues::sequenceNumber)).toList().equals(aliases);
        boolean employerChanged = !fields(stored.getEmployerName(), stored.getEmployeeReference(),
            stored.getEmployerEmailAddress(), stored.getEmployerTelephoneNumber()).equals(fields(
            job == null ? null : job.getEmployerName(), job == null ? null : value(job.getEmployeeReference()),
            job == null ? null : value(job.getEmployerEmailAddress()),
            job == null ? null : value(job.getEmployerTelephoneNumber())))
            || !fields(stored.getEmployerAddressLine1(), stored.getEmployerAddressLine2(),
                stored.getEmployerAddressLine3(),
                stored.getEmployerAddressLine4(), stored.getEmployerAddressLine5(), stored.getEmployerPostcode(),
                stored.getEmployerCountryId()).equals(address(job == null ? null : job.getEmployerAddress()));
        boolean thirdChanged = !fields(stored.getThirdPartyName(), stored.getThirdPartyRelationship(),
            stored.getThirdPartyReference()).equals(fields(third == null ? null : third.getName(),
            third == null ? null : third.getRelationship(), third == null ? null : value(third.getReference())))
            || !fields(stored.getThirdPartyAddressLine1(), stored.getThirdPartyAddressLine2(),
                stored.getThirdPartyAddressLine3(), stored.getThirdPartyAddressLine4(),
                stored.getThirdPartyAddressLine5(),
                stored.getThirdPartyPostcode(), stored.getThirdPartyCountryId())
                .equals(address(third == null ? null : third.getAddress()));
        return new RespondentAccountPartyChanges(partyChanged, aliasesChanged, employerChanged,
            !Objects.equals(optional(stored.getOtherPersonalInformation()), individual.getOtherPersonalInformation()),
            thirdChanged);
    }

    private static List<Object> address(RespondentAccountReplacePartyAddress address) {
        return address == null ? fields(null, null, null, null, null, null, null)
            : fields(address.getAddressLine1(), value(address.getAddressLine2()), value(address.getAddressLine3()),
                value(address.getAddressLine4()), value(address.getAddressLine5()), value(address.getPostcode()),
                Long.valueOf(address.getCountryId()));
    }

    private static List<Object> fields(Object... values) {
        return Arrays.stream(values).map(item -> item instanceof String text ? optional(text) : item).toList();
    }

    private static <T> T value(JsonNullable<T> wrapper) {
        return wrapper == null ? null : wrapper.orElse(null);
    }

    private static String optional(String text) {
        return text == null || text.isBlank() ? null : text;
    }

    private record AliasValues(Long id, Integer sequenceNumber, String forenames, String surname) {
    }
}
