package uk.gov.hmcts.opal.exception;

/** Safe audit marker, independent of JPA-translated exceptions and without PostgreSQL diagnostics. */
public class RespondentAccountAuditException extends RuntimeException {
    public RespondentAccountAuditException(String message) {
        super(message);
    }
}
