package uk.gov.hmcts.opal.controllers.advice;

import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import jakarta.validation.ElementKind;
import jakarta.validation.Path;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.support.AopUtils;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.jms.JmsException;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import uk.gov.hmcts.common.exceptions.standard.UnauthorizedException;
import uk.gov.hmcts.opal.common.controllers.advice.OpalProblemDetailFactory;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.exception.InvalidApplicantAccountIdException;

@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(basePackages = "uk.gov.hmcts.opal.controllers")
public class MaintenanceGlobalExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(MaintenanceGlobalExceptionHandler.class);

    @ExceptionHandler(InvalidApplicantAccountIdException.class)
    public ResponseEntity<ProblemDetail> handleInvalidApplicantAccountId(InvalidApplicantAccountIdException exception) {
        return problemResponse(HttpStatus.BAD_REQUEST, "Bad Request",
            "A request parameter value violates its constraints", "constraint-violation", null);
    }

    @ExceptionHandler(ApplicantAccountNotFoundException.class)
    public ResponseEntity<ProblemDetail> handleApplicantAccountNotFound(ApplicantAccountNotFoundException exception) {
        return problemResponse(HttpStatus.NOT_FOUND, "Not Found", "Applicant account not found.",
            "applicant-account-not-found", null);
    }

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ProblemDetail> handleUnauthorizedException(UnauthorizedException exception) {
        ProblemDetail problemDetail = OpalProblemDetailFactory.createProblemDetail(
            HttpStatus.UNAUTHORIZED, "Unauthorized", "Missing or invalid access token", "unauthorized",
            false, null, LOG
        );
        return OpalProblemDetailFactory.responseWithProblemDetail(HttpStatus.UNAUTHORIZED, problemDetail);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ProblemDetail> handleMissingServletRequestParameterException(
        MissingServletRequestParameterException exception
    ) {
        return problemResponse(
            HttpStatus.BAD_REQUEST,
            "Bad Request",
            "A required request parameter is missing",
            "missing-required-parameter",
            exception
        );
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ProblemDetail> handleMethodArgumentTypeMismatchException(
        MethodArgumentTypeMismatchException exception
    ) {
        Class<?> requiredType = exception.getRequiredType();
        String expectedType = requiredType == null ? "the required type" : requiredType.getSimpleName();
        String detail = "Parameter '" + exception.getName() + "' must be of type " + expectedType;
        ProblemDetail problem = OpalProblemDetailFactory.createProblemDetail(
            HttpStatus.BAD_REQUEST, "Bad Request", detail, "type-mismatch", false, null, LOG
        );
        return OpalProblemDetailFactory.responseWithProblemDetail(HttpStatus.BAD_REQUEST, problem);
    }

    @ExceptionHandler(DataAccessResourceFailureException.class)
    public ResponseEntity<ProblemDetail> handleDataAccessResourceFailureException(
        DataAccessResourceFailureException exception
    ) {
        ProblemDetail problem = OpalProblemDetailFactory.createProblemDetail(
            HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable", "Opal database is currently unavailable",
            "database-unavailable", true, null, LOG
        );
        return OpalProblemDetailFactory.responseWithProblemDetail(HttpStatus.SERVICE_UNAVAILABLE, problem);
    }

    @ExceptionHandler(JmsException.class)
    public ResponseEntity<ProblemDetail> handleJmsException(JmsException exception) {
        return problemResponse(HttpStatus.SERVICE_UNAVAILABLE, "Service Unavailable",
            "Messaging service is currently unavailable", "messaging-unavailable", null);
    }

    @ExceptionHandler(ResourceConflictException.class)
    public ResponseEntity<ProblemDetail> handleResourceConflictException(ResourceConflictException exception) {
        return problemResponse(HttpStatus.CONFLICT, "Conflict", "A conflict occurred with the requested resource",
            "resource-conflict", null);
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<ProblemDetail> handleOptimisticLockingFailure(
        ObjectOptimisticLockingFailureException exception
    ) {
        return problemResponse(HttpStatus.CONFLICT, "Conflict", "Conflict updating record. Please try again.",
            "optimistic-locking", null);
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ProblemDetail> handleIllegalStateException(IllegalStateException exception) {
        return problemResponse(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "Internal Server Error",
            "An unexpected error occurred while processing your request",
            "internal-server-error",
            null
        );
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ProblemDetail> handleConstraintViolationException(
        ConstraintViolationException exception
    ) {
        if (containsOnlyControllerParameterViolations(exception)) {
            return problemResponse(
                HttpStatus.BAD_REQUEST,
                "Bad Request",
                "A request parameter value violates its constraints",
                "constraint-violation",
                exception
            );
        }

        return problemResponse(
            HttpStatus.INTERNAL_SERVER_ERROR,
            "Internal Server Error",
            "An unexpected error occurred while processing your request",
            "internal-server-error",
            exception
        );
    }

    private boolean containsOnlyControllerParameterViolations(ConstraintViolationException exception) {
        return !exception.getConstraintViolations().isEmpty()
            && exception.getConstraintViolations().stream().allMatch(this::isControllerParameterViolation);
    }

    private boolean isControllerParameterViolation(ConstraintViolation<?> violation) {
        Object rootBean = violation.getRootBean();
        Class<?> rootBeanClass = rootBean == null
            ? violation.getRootBeanClass()
            : AopUtils.getTargetClass(rootBean);

        if (!AnnotatedElementUtils.hasAnnotation(rootBeanClass, Controller.class)) {
            return false;
        }

        for (Path.Node node : violation.getPropertyPath()) {
            if (node.getKind() == ElementKind.PARAMETER) {
                return true;
            }
        }
        return false;
    }

    private ResponseEntity<ProblemDetail> problemResponse(
        HttpStatus status,
        String title,
        String detail,
        String type,
        Exception exception
    ) {
        ProblemDetail problemDetail = OpalProblemDetailFactory.createProblemDetail(
            status,
            title,
            detail,
            type,
            false,
            exception,
            LOG
        );
        return OpalProblemDetailFactory.responseWithProblemDetail(status, problemDetail);
    }
}
