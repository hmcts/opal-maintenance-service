package uk.gov.hmcts.opal.exception;

/** Safe parameter conversion failure; never carries the supplied value. */
public class InvalidApplicantAccountIdException extends RuntimeException {
    public InvalidApplicantAccountIdException() {
        super("A request parameter value violates its constraints");
    }
}
