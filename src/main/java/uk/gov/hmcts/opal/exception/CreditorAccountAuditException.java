package uk.gov.hmcts.opal.exception;

/** A failed creditor audit whose database values must not enter HTTP or diagnostic logs. */
public class CreditorAccountAuditException extends RuntimeException {

    public CreditorAccountAuditException(String message) {
        super(message);
    }
}
