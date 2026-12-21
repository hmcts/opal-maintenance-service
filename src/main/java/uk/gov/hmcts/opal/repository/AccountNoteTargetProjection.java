package uk.gov.hmcts.opal.repository;

/** Only the receiving root's identity, stored owner and governing version are needed to add a note. */
public interface AccountNoteTargetProjection {

    Long getAccountId();

    Short getBusinessUnitId();

    Long getVersionNumber();
}
