package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyAddress;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyAlias;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyContact;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyDetails;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyEmployment;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyThirdParty;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyProjection;

import java.time.LocalDate;
import java.time.Period;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public abstract class RespondentAccountPartyMapper {

    /** Maps validated, ordered database rows directly into the JSON response DTO. */
    public RespondentAccountPartyResponse toResponse(
        List<RespondentAccountPartyProjection> rows, LocalDate today
    ) {
        var row = rows.getFirst();
        var response = responseFields(row);
        completeIndividual(response.getRespondentAccountParty().getIndividualDetails(), rows, today);
        return response;
    }

    /** Maps the saved database rows into the PUT response, including generated associated-record IDs. */
    public RespondentAccountReplacePartyResponse toReplacementResponse(
        List<RespondentAccountPartyProjection> rows, LocalDate today
    ) {
        var response = replacementFields(rows.getFirst());
        completeIndividual(response.getRespondentAccountParty().getIndividualDetails(), rows, today);
        return response;
    }

    private void completeIndividual(RespondentAccountPartyIndividual individual,
                                    List<RespondentAccountPartyProjection> rows, LocalDate today) {
        individual.setAliases(aliases(rows));
        individual.setAge(completedYears(rows.getFirst().getDateOfBirth(), today));
    }

    // MapStruct implements these protected hooks; public methods map database rows to JSON DTOs.
    // BIGINT IDs become decimal strings at the JSON boundary so browsers cannot round them.
    @Mapping(target = "respondentAccountParty", source = ".")
    protected abstract RespondentAccountPartyResponse responseFields(RespondentAccountPartyProjection row);

    @Mapping(target = "respondentAccountParty", source = ".")
    protected abstract RespondentAccountReplacePartyResponse replacementFields(RespondentAccountPartyProjection row);

    @Mapping(target = "individualDetails", source = ".")
    @Mapping(target = "addressDetails", source = ".", qualifiedByName = "respondentAddress")
    @Mapping(target = "contactDetails", source = ".", qualifiedByName = "contact")
    @Mapping(target = "employmentDetails", source = ".", qualifiedByName = "employment")
    @Mapping(target = "thirdPartyDetails", source = ".", qualifiedByName = "thirdParty")
    protected abstract RespondentAccountPartyDetails details(RespondentAccountPartyProjection party);

    @Mapping(target = "age", ignore = true)
    @Mapping(target = "aliases", ignore = true)
    @Mapping(target = "restrictionReason", expression = "java(Boolean.TRUE.equals("
        + "party.getRestrictPersonalInformation()) ? party.getRestrictionReason() : null)")
    protected abstract RespondentAccountPartyIndividual individual(RespondentAccountPartyProjection party);

    @Named("respondentAddress")
    protected abstract RespondentAccountPartyAddress address(RespondentAccountPartyProjection party);

    @Named("contact")
    protected RespondentAccountPartyContact contact(RespondentAccountPartyProjection party) {
        return Stream.of(party.getPrimaryEmailAddress(), party.getSecondaryEmailAddress(),
            party.getMainTelephoneNumber(), party.getOtherTelephoneNumber()).anyMatch(Objects::nonNull)
            ? contactFields(party) : null;
    }

    protected abstract RespondentAccountPartyContact contactFields(RespondentAccountPartyProjection party);

    @Named("employment")
    protected RespondentAccountPartyEmployment employment(RespondentAccountPartyProjection party) {
        // Include any stored employment data; the response schema rejects incomplete details.
        return Stream.of(party.getEmployerName(), party.getEmployerAddressLine1(), party.getEmployerAddressLine2(),
            party.getEmployerAddressLine3(), party.getEmployerAddressLine4(), party.getEmployerAddressLine5(),
            party.getEmployerPostcode(), party.getEmployerCountryId(), party.getEmployeeReference(),
            party.getEmployerEmailAddress(), party.getEmployerTelephoneNumber()).anyMatch(Objects::nonNull)
            ? employmentFields(party) : null;
    }

    @Mapping(target = "employerAddress", source = ".", qualifiedByName = "employerAddress")
    protected abstract RespondentAccountPartyEmployment employmentFields(RespondentAccountPartyProjection party);

    @Named("employerAddress")
    @Mapping(target = "addressLine1", source = "employerAddressLine1")
    @Mapping(target = "addressLine2", source = "employerAddressLine2")
    @Mapping(target = "addressLine3", source = "employerAddressLine3")
    @Mapping(target = "addressLine4", source = "employerAddressLine4")
    @Mapping(target = "addressLine5", source = "employerAddressLine5")
    @Mapping(target = "postcode", source = "employerPostcode")
    @Mapping(target = "countryId", source = "employerCountryId")
    @Mapping(target = "countryName", source = "employerCountryName")
    protected abstract RespondentAccountPartyAddress employerAddress(RespondentAccountPartyProjection party);

    @Named("thirdParty")
    protected RespondentAccountPartyThirdParty thirdParty(RespondentAccountPartyProjection party) {
        return party.getThirdPartyContactId() == null ? null : thirdPartyFields(party);
    }

    @Mapping(target = "name", source = "thirdPartyName")
    @Mapping(target = "relationship", source = "thirdPartyRelationship")
    @Mapping(target = "reference", source = "thirdPartyReference")
    @Mapping(target = "address", source = ".", qualifiedByName = "thirdPartyAddress")
    protected abstract RespondentAccountPartyThirdParty thirdPartyFields(RespondentAccountPartyProjection party);

    @Named("thirdPartyAddress")
    @Mapping(target = "addressLine1", source = "thirdPartyAddressLine1")
    @Mapping(target = "addressLine2", source = "thirdPartyAddressLine2")
    @Mapping(target = "addressLine3", source = "thirdPartyAddressLine3")
    @Mapping(target = "addressLine4", source = "thirdPartyAddressLine4")
    @Mapping(target = "addressLine5", source = "thirdPartyAddressLine5")
    @Mapping(target = "postcode", source = "thirdPartyPostcode")
    @Mapping(target = "countryId", source = "thirdPartyCountryId")
    @Mapping(target = "countryName", source = "thirdPartyCountryName")
    protected abstract RespondentAccountPartyAddress thirdPartyAddress(RespondentAccountPartyProjection party);

    private List<RespondentAccountPartyAlias> aliases(List<RespondentAccountPartyProjection> rows) {
        // A missing LEFT JOIN alias becomes []; otherwise preserve the repository's numeric ordering.
        return rows.stream()
            .filter(row -> row.getAliasId() != null)
            .map(this::alias)
            .toList();
    }

    private RespondentAccountPartyAlias alias(RespondentAccountPartyProjection row) {
        return new RespondentAccountPartyAlias()
            .aliasId(row.getAliasId().toString())
            .sequenceNumber(row.getAliasSequenceNumber())
            .forenames(row.getAliasForenames())
            .surname(row.getAliasSurname());
    }

    private static String completedYears(LocalDate dob, LocalDate today) {
        return dob == null ? null : Integer.toString(Period.between(dob, today).getYears());
    }
}
