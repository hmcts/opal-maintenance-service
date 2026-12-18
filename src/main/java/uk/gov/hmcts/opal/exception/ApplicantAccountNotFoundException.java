package uk.gov.hmcts.opal.exception;

public class ApplicantAccountNotFoundException extends RuntimeException {

    public ApplicantAccountNotFoundException() {
        super("Applicant account not found.");
    }
}
