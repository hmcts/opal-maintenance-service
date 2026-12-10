package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateRequest;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;
import uk.gov.hmcts.opal.logging.RespondentAccountAlterationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountCaseInformationMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationProjection;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;

/** Owns the complete account-comment amendment and its transaction. */
@Service
@RequiredArgsConstructor
public class RespondentAccountCommentUpdater {
    private final RespondentAccountCaseInformationRepository caseInformationRepository;
    private final RespondentAccountWriteRepository accounts;
    private final MaintenanceUserService users;
    private final IfMatchValidator ifMatchValidator;
    private final RespondentAccountAuditRepository audit;
    private final RespondentAccountCaseInformationMapper mapper;
    private final RespondentAccountResponseValidator responses;
    private final RespondentAccountAlterationLogger alterationLogger;
    private final EntityManager entityManager;
    private final Clock clock;

    @Transactional
    public VersionedResponse<RespondentAccountUpdateResponse> update(
        Long accountId,
        String ifMatch,
        RespondentAccountUpdateRequest request) {
        var rows = caseInformationRepository.findAccountComment(accountId);
        var initialValues = rows.stream()
            .findFirst()
            .orElseThrow(() -> new EntityNotFoundException("Respondent account case information not found"));

        // 1. Check permission in the stored Business Unit and reject a stale version before accepting a no-op.
        final var user = users.requireAuthorisedUser(
            initialValues.getBusinessUnitId(),
            ACCOUNT_MAINTENANCE);

        final long expectedVersion = ifMatchValidator.checkAgainstCurrentVersion(
            ifMatch, initialValues.getVersionNumber());
        validateSnapshot(rows);

        // An empty comment removes it; a stored legacy empty string is equivalent to null for comparison.
        String comment = emptyToNull(request.getAccountComment());
        if (Objects.equals(comment, emptyToNull(initialValues.getAccountComment()))) {
            return response(initialValues);
        }

        validateAmendmentMetadata(expectedVersion, user);

        final var writable = caseInformationRepository.findById(accountId)
            .orElseThrow(() -> new EntityNotFoundException("Respondent account case information not found"));

        final var occurredAt = clock.instant();

        // 2. Capture the old values, apply this editor's change, then record the values and actor.
        audit.initialise(accountId);
        writable.setAccountComment(comment);
        entityManager.flush();
        audit.finalise(accountId, initialValues.getBusinessUnitId(), user.businessUnitUserId());

        // 3. Commit the business change, amendment history and conditional version update together.
        // The transaction commits after this method returns; a conflict rolls back every write.
        long version = accounts.advanceVersionIfCurrent(accountId, expectedVersion);
        var saved = loadSnapshot(accountId);
        ifMatchValidator.checkVersionsMatch(saved.getVersionNumber(), version);
        var result = response(saved);

        // 4. Queue Alteration publication; the existing listener publishes only after a successful commit.
        alterationLogger.logCaseInformation(saved.getRespondentPartyId(), user, occurredAt);
        return result;
    }

    private RespondentAccountCaseInformationProjection loadSnapshot(Long accountId) {
        var rows = caseInformationRepository.findAccountComment(accountId);
        validateSnapshot(rows);
        return rows.getFirst();
    }

    private VersionedResponse<RespondentAccountUpdateResponse> response(
        RespondentAccountCaseInformationProjection row) {
        var response = mapper.toCommentResponse(row);
        responses.validate(response);
        return new VersionedResponse<>(response, row.getVersionNumber());
    }

    private static void validateSnapshot(List<RespondentAccountCaseInformationProjection> rows) {
        if (rows.isEmpty()) {
            throw new EntityNotFoundException("Respondent account case information not found");
        }
        if (rows.size() > 1) {
            throw new IllegalStateException("Respondent case-information relationships are ambiguous");
        }
        // Trust the stored Respondent target; retain the association presence and cardinality checks.
        if (rows.getFirst().getRespondentPartyId() == null) {
            throw new EntityNotFoundException("Respondent account case information not found");
        }
    }

    private static void validateAmendmentMetadata(long expectedVersion, MaintenanceUser user) {
        if (expectedVersion == Long.MAX_VALUE
            || user.businessUnitUserId() == null
            || user.businessUnitUserId().isBlank()
            || user.businessUnitUserId().length() > 20) {
            throw new IllegalStateException("Respondent account amendment metadata is invalid");
        }
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
