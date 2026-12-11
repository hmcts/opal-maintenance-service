package uk.gov.hmcts.opal.controllers.advice;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;
import uk.gov.hmcts.opal.common.controllers.advice.OpalGlobalExceptionHandler;
import uk.gov.hmcts.opal.common.controllers.advice.OpalProblemDetailFactory;

import java.util.List;

import static org.springframework.web.util.ServletRequestPathUtils.getParsedRequestPath;
import static org.springframework.web.util.ServletRequestPathUtils.hasParsedRequestPath;
import static org.springframework.web.util.ServletRequestPathUtils.parseAndCache;

// Negotiation can fail before controller selection; only explicitly listed read routes override shared behaviour.
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
@RequiredArgsConstructor
public class RespondentAccountReadExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(RespondentAccountReadExceptionHandler.class);
    private static final List<PathPattern> READ_PATHS = List.of(
        PathPatternParser.defaultInstance.parse("/respondent-accounts/{respondentAccountId}/at-a-glance"),
        PathPatternParser.defaultInstance.parse("/respondent-accounts/{respondentAccountId}/header-summary"),
        PathPatternParser.defaultInstance.parse("/respondent-accounts/{respondentAccountId}"
            + "/respondent-account-party")
    );

    private final OpalGlobalExceptionHandler sharedHandler;

    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ProblemDetail> handleHttpMediaTypeNotAcceptableException(
        HttpMediaTypeNotAcceptableException exception, HttpServletRequest request
    ) {
        if (!isSupportedRead(request)) {
            return sharedHandler.handleHttpMediaTypeNotAcceptableException(exception);
        }

        var problem = OpalProblemDetailFactory.createProblemDetail(
            HttpStatus.NOT_ACCEPTABLE, "Not Acceptable",
            "The requested media type cannot be produced by the server", "not-acceptable", false, null, LOG
        );
        return OpalProblemDetailFactory.responseWithProblemDetail(HttpStatus.NOT_ACCEPTABLE, problem);
    }

    private boolean isSupportedRead(HttpServletRequest request) {
        if ("GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod())) {
            var path = hasParsedRequestPath(request)
                ? getParsedRequestPath(request)
                : parseAndCache(request);
            return READ_PATHS.stream().anyMatch(pattern -> pattern.matches(path.pathWithinApplication()));
        } else {
            return false;
        }
    }
}
