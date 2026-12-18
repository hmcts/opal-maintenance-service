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
import uk.gov.hmcts.opal.exception.CreditorAccountAuditException;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateRequest;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import java.sql.SQLException;

import static uk.gov.hmcts.opal.exception.RequestValidationError.INVALID_REQUEST;

/** Keeps rollback and commit-time diagnostic translation outside the transactional updater's proxy. */
@Service
@RequiredArgsConstructor
public class MinorCreditorAccountUpdateService {

    private final MinorCreditorAccountUpdater updater;
    private final CreditorAccountRepository accounts;
    private final IfMatchValidator versions;

    public VersionedResponse<MinorCreditorAccountDetailsResponse> update(
        Long accountId, String ifMatch, MinorCreditorAccountUpdateRequest request) {
        if (request == null || request.getMinorCreditorDetails() == null) {
            throw new OpalApiException(INVALID_REQUEST, "Invalid Minor Creditor account details");
        }
        try {
            return updater.update(accountId, ifMatch, request);
        } catch (CreditorAccountAuditException auditFailure) {
            // This boundary runs after rollback; read only the governing token to establish a genuine race.
            if (versionChanged(accountId, ifMatch)) {
                throw new ResourceConflictException("Minor Creditor account changed since it was loaded");
            }
            throw auditFailure;
        } catch (GenericJDBCException | JpaSystemException | TransactionSystemException persistenceFailure) {
            throw withoutSensitiveDiagnostics(persistenceFailure);
        }
    }

    private boolean versionChanged(Long accountId, String ifMatch) {
        long expected = versions.parseIfMatch(ifMatch);
        try {
            return accounts.findVersionNumber(accountId).filter(current -> current >= 0 && current != expected)
                .isPresent();
        } catch (DataAccessException | TransactionException classificationFailure) {
            return false;
        }
    }

    private static RuntimeException withoutSensitiveDiagnostics(RuntimeException failure) {
        var cause = NestedExceptionUtils.getMostSpecificCause(failure);
        String sqlState = cause instanceof SQLException sqlFailure ? sqlFailure.getSQLState() : null;
        if (sqlState != null && !sqlState.matches("[0-9A-Z]{5}")) {
            sqlState = null;
        }
        var safeCause = new SQLException("Minor Creditor update failed: failure_type="
            + failure.getClass().getSimpleName() + " sql_state=" + (sqlState == null ? "unknown" : sqlState), sqlState);
        if (failure instanceof GenericJDBCException) {
            return new GenericJDBCException("Minor Creditor persistence failed", safeCause);
        }
        if (failure instanceof JpaSystemException) {
            return new JpaSystemException(new PersistenceException("Minor Creditor persistence failed", safeCause));
        }
        return new TransactionSystemException("Minor Creditor transaction failed", safeCause);
    }
}
