package uk.gov.hmcts.opal.service;

import jakarta.persistence.PersistenceException;
import lombok.RequiredArgsConstructor;
import org.hibernate.exception.GenericJDBCException;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.dao.DataAccessException;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.TransactionSystemException;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.exception.RespondentAccountAuditException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateRequest;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import java.sql.SQLException;

import static uk.gov.hmcts.opal.exception.RequestValidationError.INVALID_REQUEST;

/** Validates the selected editor, determines its update type and delegates the complete amendment. */
@Service
@RequiredArgsConstructor
public class RespondentAccountCaseInformationService {
    private final RespondentAccountCaseTypeUpdater caseTypeUpdater;
    private final RespondentAccountCommentUpdater commentUpdater;
    private final RespondentAccountAuthorityUpdater authorityUpdater;
    private final RespondentAccountCaseInformationRepository repository;
    private final IfMatchValidator ifMatchValidator;

    public VersionedResponse<RespondentAccountUpdateResponse> update(
        Long accountId,
        String ifMatch,
        RespondentAccountUpdateRequest request) {

        validateRequest(request);
        var updateType = getUpdateType(request);

        try {
            return switch (updateType) {
                case CASE_TYPE -> caseTypeUpdater.update(accountId, ifMatch, request);
                case COMMENT -> commentUpdater.update(accountId, ifMatch, request);
                case AUTHORITY -> authorityUpdater.update(accountId, ifMatch, request);
            };
        } catch (RespondentAccountAuditException auditFailure) {
            // Each updater's transaction proxy completes rollback before control returns to this coordinator.
            if (versionChangedSinceRequest(accountId, ifMatch)) {
                throw new ResourceConflictException("Respondent account changed since it was loaded");
            }
            throw auditFailure;
        } catch (GenericJDBCException | JpaSystemException | TransactionSystemException persistenceFailure) {
            // Rollback is complete. Keep the shared HTTP category without exposing database row values to its logger.
            throw withoutSensitiveDiagnostics(persistenceFailure);
        }
    }

    private static RuntimeException withoutSensitiveDiagnostics(RuntimeException failure) {
        var cause = NestedExceptionUtils.getMostSpecificCause(failure);
        String sqlState = cause instanceof SQLException sqlFailure ? sqlFailure.getSQLState() : null;
        // SQLSTATE is diagnostic metadata; reject arbitrary text supplied through an unexpected driver/cause.
        if (sqlState != null && !sqlState.matches("[0-9A-Z]{5}")) {
            sqlState = null;
        }
        var safeCause = new SQLException("Respondent account update failed: failure_type="
            + failure.getClass().getSimpleName() + " sql_state=" + (sqlState == null ? "unknown" : sqlState), sqlState);
        // The existing common handlers use the exception category and SQLSTATE for Problem JSON and retry metadata.
        if (failure instanceof GenericJDBCException) {
            return new GenericJDBCException("Respondent account persistence failed", safeCause);
        }
        if (failure instanceof JpaSystemException) {
            return new JpaSystemException(new PersistenceException("Respondent account persistence failed", safeCause));
        }
        return new TransactionSystemException("Respondent account transaction failed", safeCause);
    }

    private boolean versionChangedSinceRequest(Long accountId, String ifMatch) {
        long expected = ifMatchValidator.parseIfMatch(ifMatch);
        try {
            return repository.findVersionNumber(accountId)
                .filter(version -> version >= 0 && version != expected)
                .isPresent();
        } catch (DataAccessException | TransactionException versionReadFailure) {
            // A failed classification read cannot establish a conflict; preserve the original audit failure.
            return false;
        }
    }

    private static void validateRequest(RespondentAccountUpdateRequest request) {
        if (request == null) {
            throw new OpalApiException(INVALID_REQUEST, "Invalid case-information request");
        }
        int groups = (request.getCaseType() == null ? 0 : 1)
            + (request.getAccountComment() == null ? 0 : 1)
            + (request.getAuthority() == null ? 0 : 1);
        if (groups != 1) {
            throw new OpalApiException(INVALID_REQUEST, "Invalid case-information request");
        }
    }

    private static UpdateType getUpdateType(RespondentAccountUpdateRequest request) {
        if (request.getCaseType() != null) {
            return UpdateType.CASE_TYPE;
        }
        if (request.getAccountComment() != null) {
            return UpdateType.COMMENT;
        }
        return UpdateType.AUTHORITY;
    }

    private enum UpdateType { CASE_TYPE, COMMENT, AUTHORITY }
}
