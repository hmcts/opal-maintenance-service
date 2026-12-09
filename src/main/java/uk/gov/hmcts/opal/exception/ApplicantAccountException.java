package uk.gov.hmcts.opal.exception;

import uk.gov.hmcts.opal.common.exception.OpalApiException;

/** Carries fixed safe Applicant lookup problems without stored or request values. */
public class ApplicantAccountException extends OpalApiException {

    public ApplicantAccountException(ApplicantAccountError error, String detail) {
        super(error, detail);
    }

    public String problemType() {
        return switch ((ApplicantAccountError) getError()) {
            case VERSION_UNAVAILABLE -> "applicant-version-unavailable";
        };
    }
}
