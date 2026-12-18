package uk.gov.hmcts.opal.dto;

import lombok.Builder;

import java.math.BigDecimal;

/** Minimal live-account projection consumed by the Applicant header operation. */
@Builder(toBuilder = true)
public record ApplicantAccountHeaderData(
    Long applicantAccountId,
    Long respondentAccountId,
    Long applicantAccountPartyId,
    Long partyId,
    String accountNumber,
    Short businessUnitId,
    Long versionNumber,
    String accountStatus,
    Boolean organisation,
    String organisationName,
    String title,
    String forenames,
    String surname,
    Boolean isCreditor,
    BigDecimal awaitingPayout,
    Boolean paymentHold,
    Boolean accountExists) {
}
