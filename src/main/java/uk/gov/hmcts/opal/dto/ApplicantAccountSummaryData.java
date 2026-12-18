package uk.gov.hmcts.opal.dto;

import lombok.Builder;

/** Only the database columns needed by the Applicant summary response and its processing event. */
@Builder(toBuilder = true)
public record ApplicantAccountSummaryData(
    Long applicantAccountId,
    Long applicantAccountPartyId,
    Long partyId,
    String accountNumber,
    Long versionNumber,
    Boolean payByBacs,
    Boolean isCreditor,
    Boolean organisation,
    String organisationName,
    String title,
    String forenames,
    String surname,
    java.time.LocalDate birthDate,
    Boolean restrictPersonalInformation,
    String addressLine1,
    String addressLine2,
    String addressLine3,
    String addressLine4,
    String addressLine5,
    String postcode,
    Long countryId,
    Long respondentAccountId,
    String respondentAccountNumber,
    Long respondentPartyId,
    String respondentTitle,
    String respondentForenames,
    String respondentSurname,
    Boolean respondentRestrictPersonalInformation) { }
