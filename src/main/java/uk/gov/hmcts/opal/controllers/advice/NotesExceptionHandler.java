package uk.gov.hmcts.opal.controllers.advice;

import jakarta.persistence.OptimisticLockException;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.exception.GenericJDBCException;
import org.hibernate.exception.JDBCConnectionException;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.dao.InvalidDataAccessResourceUsageException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import uk.gov.hmcts.opal.common.controllers.advice.OpalProblemDetailFactory;
import uk.gov.hmcts.opal.controllers.NotesApiController;
import uk.gov.hmcts.opal.exception.ResourceConflictException;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;

/** Keeps native note/SQL diagnostics out of logs without changing another API's error policy. */
@Slf4j
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(assignableTypes = NotesApiController.class)
public class NotesExceptionHandler {

    @ExceptionHandler({DataIntegrityViolationException.class, JpaSystemException.class, GenericJDBCException.class,
        InvalidDataAccessResourceUsageException.class, InvalidDataAccessApiUsageException.class})
    public ResponseEntity<ProblemDetail> handlePersistenceFailure(RuntimeException exception) {
        HttpStatus status = failureStatus(exception);
        var problem = OpalProblemDetailFactory.createProblemDetail(status, status.getReasonPhrase(),
            "The account note request could not be confirmed", "account-note-persistence", false, null, log);
        return OpalProblemDetailFactory.responseWithProblemDetail(status, problem);
    }

    private static HttpStatus failureStatus(RuntimeException failure) {
        // A wrapper must not turn a real timeout, outage or concurrent-write conflict into a generic 500.
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof QueryTimeoutException || cause instanceof jakarta.persistence.QueryTimeoutException
                || cause instanceof org.hibernate.QueryTimeoutException || cause instanceof SQLTimeoutException) {
                return HttpStatus.REQUEST_TIMEOUT;
            }
            if (cause instanceof DataAccessResourceFailureException || cause instanceof JDBCConnectionException
                || cause instanceof SQLException sql && sql.getSQLState() != null
                && sql.getSQLState().startsWith("08")) {
                return HttpStatus.SERVICE_UNAVAILABLE;
            }
            if (cause instanceof ObjectOptimisticLockingFailureException || cause instanceof OptimisticLockException
                || cause instanceof ResourceConflictException) {
                return HttpStatus.CONFLICT;
            }
        }
        return failure instanceof DataIntegrityViolationException
            ? HttpStatus.CONFLICT : HttpStatus.INTERNAL_SERVER_ERROR;
    }
}
