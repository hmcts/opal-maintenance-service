package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.CannotCreateTransactionException;
import uk.gov.hmcts.opal.authorisation.MajorCreditorAccountAccess;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.RequestValidationError;
import uk.gov.hmcts.opal.generated.model.MajorCreditorAccountHeaderSummaryResponse;

@Service
@RequiredArgsConstructor
public class MajorCreditorAccountHeaderService {
    private final MajorCreditorAccountAccess access;
    private final MajorCreditorAccountHeaderReader reader;

    public VersionedResponse<MajorCreditorAccountHeaderSummaryResponse> getMajorCreditorAccountHeaderSummary(Long id) {
        access.requireViewer();
        if (id == null || id <= 0) {
            throw new OpalApiException(RequestValidationError.INVALID_REQUEST,
                "Account identifiers must be positive integers");
        }
        try {
            return reader.read(id);
        } catch (CannotCreateTransactionException exception) {
            throw new DataAccessResourceFailureException("Major creditor header database is unavailable");
        }
    }
}
