package uk.gov.hmcts.opal.exception;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import uk.gov.hmcts.opal.common.exception.OpalApiError;

@Getter
@RequiredArgsConstructor
public enum ApplicantAccountError implements OpalApiError {
    VERSION_UNAVAILABLE("003", HttpStatus.CONFLICT, "Applicant version unavailable");

    private final String errorTypePrefix = "APPLICANT_ACCOUNT";
    private final String errorTypeNumeric;
    private final HttpStatus httpStatus;
    private final String title;
}
