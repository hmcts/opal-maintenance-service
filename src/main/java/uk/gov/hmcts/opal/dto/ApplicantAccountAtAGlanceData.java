package uk.gov.hmcts.opal.dto;

import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantPartyEntity;

/** One stored Applicant association; adapters must retain conflicting associations as separate rows. */
public record ApplicantAccountAtAGlanceData(ApplicantCreditorEntity applicant, Long relationshipId,
    Long respondentAccountId, String respondentAccountNumber, ApplicantPartyEntity respondent,
    boolean creditor, Boolean payByBacs) { }
