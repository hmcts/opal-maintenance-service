package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Context;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;
import org.openapitools.jackson.nullable.JsonNullable;
import uk.gov.hmcts.opal.generated.model.RespondentAccountApplicantIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountApplicantSummary;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAuthoritySummary;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryAddress;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryContact;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryOrganisation;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryParty;
import uk.gov.hmcts.opal.repository.RespondentAccountSummaryProjection;

import java.time.LocalDate;
import java.time.Period;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR, uses = JsonNullable.class)
public interface RespondentAccountSummaryMapper {

    // BIGINT IDs use decimal strings at the API boundary so browser JSON parsing cannot round them.
    @Mapping(target = "individualDetails", source = ".", qualifiedByName = "respondentIndividual")
    @Mapping(target = "addressDetails", source = ".", qualifiedByName = "respondentAddress")
    @Mapping(target = "contactDetails", source = "respondentPrimaryEmailAddress")
    @Mapping(target = "applicantAccountParty", source = ".", qualifiedByName = "applicant")
    @Mapping(target = "authority", source = ".", qualifiedByName = "authority")
    @Mapping(target = "comment", source = "accountComment")
    @Mapping(target = "enforcementStatusSummary",
        expression = "java(org.openapitools.jackson.nullable.JsonNullable.of(null))")
    RespondentAccountAtAGlanceResponse toResponse(RespondentAccountSummaryProjection row, @Context LocalDate today);

    @Named("respondentIndividual")
    @Mapping(target = "title", source = "respondentTitle")
    @Mapping(target = "forenames", source = "respondentForenames")
    @Mapping(target = "surname", source = "respondentSurname")
    @Mapping(target = "dateOfBirth", source = "respondentBirthDate")
    @Mapping(target = "age", source = "respondentBirthDate", qualifiedByName = "completedYears")
    @Mapping(target = "restrictPersonalInformation", source = "respondentRestrictPersonalInformation")
    RespondentAccountSummaryIndividual respondentIndividual(
        RespondentAccountSummaryProjection row, @Context LocalDate today);

    @Named("respondentAddress")
    @Mapping(target = "addressLine1", source = "respondentAddressLine1")
    @Mapping(target = "addressLine2", source = "respondentAddressLine2")
    @Mapping(target = "addressLine3", source = "respondentAddressLine3")
    @Mapping(target = "addressLine4", source = "respondentAddressLine4")
    @Mapping(target = "addressLine5", source = "respondentAddressLine5")
    @Mapping(target = "postcode", source = "respondentPostcode")
    @Mapping(target = "countryId", source = "respondentCountryId")
    @Mapping(target = "countryName", source = "respondentCountryName")
    RespondentAccountSummaryAddress respondentAddress(RespondentAccountSummaryProjection row);

    @Named("authority")
    RespondentAccountAuthoritySummary authority(RespondentAccountSummaryProjection row);

    @Named("completedYears")
    default String completedYears(LocalDate birthDate, @Context LocalDate today) {
        return birthDate == null ? null : Integer.toString(Period.between(birthDate, today).getYears());
    }

    default RespondentAccountSummaryContact contact(String emailAddress) {
        return emailAddress == null ? null
            : new RespondentAccountSummaryContact().primaryEmailAddress(emailAddress);
    }

    @Named("applicant")
    default RespondentAccountApplicantSummary applicant(RespondentAccountSummaryProjection row) {
        if (row.getApplicantAccountId() == null) {
            return null;
        }
        return applicantSummary(row);
    }

    @Mapping(target = "applicantPartyType", constant = "APPLICANT")
    @Mapping(target = "partyDetails", source = ".", qualifiedByName = "applicantParty")
    RespondentAccountApplicantSummary applicantSummary(RespondentAccountSummaryProjection row);

    @Named("applicantParty")
    default RespondentAccountSummaryParty applicantParty(RespondentAccountSummaryProjection row) {
        RespondentAccountSummaryParty party = new RespondentAccountSummaryParty()
            .organisation(Boolean.TRUE.equals(row.getApplicantOrganisation()));
        if (Boolean.TRUE.equals(row.getApplicantOrganisation())) {
            party.organisationDetails(new RespondentAccountSummaryOrganisation()
                .organisationName(row.getApplicantOrganisationName()));
        } else {
            party.individualDetails(applicantIndividual(row));
        }
        return party;
    }

    @Mapping(target = "title", source = "applicantTitle")
    @Mapping(target = "forenames", source = "applicantForenames")
    @Mapping(target = "surname", source = "applicantSurname")
    @Mapping(target = "restrictPersonalInformation", source = "applicantRestrictPersonalInformation")
    RespondentAccountApplicantIndividual applicantIndividual(RespondentAccountSummaryProjection row);
}
