package uk.gov.hmcts.opal.dto;

import java.math.BigDecimal;

/** One Applicant association and its header projection, supplied by the persistence adapter. */
public record ApplicantAccountHeaderData(Long applicantAccountId, Long respondentAccountId,
    Long relationshipId, Long partyId, String accountNumber, Short businessUnitId, Long version,
    Boolean organisation, String title, String forenames, String surname, String organisationName,
    String respondentStatus, boolean creditor, BigDecimal awaitingPayout, Boolean holdPayout) { }
