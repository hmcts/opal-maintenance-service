package uk.gov.hmcts.opal.event;

/** Roles of the personal-data owners identified by live account processing events. */
public enum AccountParticipantCategory {
    RESPONDENT,
    APPLICANT,
    THIRD_PARTY,
    EMPLOYER,
    MINOR_CREDITOR
}
