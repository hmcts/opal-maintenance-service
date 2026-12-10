package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.entity.RespondentAccountAssociationEntity;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateRequest;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;
import uk.gov.hmcts.opal.logging.RespondentAccountAlterationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountCaseInformationMapper;
import uk.gov.hmcts.opal.repository.MajorCreditorRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountAssociationRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationProjection;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;

import java.time.Clock;
import java.util.List;
import java.util.Objects;

import static java.lang.Boolean.TRUE;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;
import static uk.gov.hmcts.opal.exception.RequestValidationError.INVALID_REQUEST;

/** Owns the complete Authority amendment, including its association and two references. */
@Service
@RequiredArgsConstructor
public class RespondentAccountAuthorityUpdater {
    private final RespondentAccountCaseInformationRepository repository;
    private final RespondentAccountWriteRepository accounts;
    private final MaintenanceUserService users;
    private final IfMatchValidator ifMatchValidator;
    private final RespondentAccountAuditRepository audit;
    private final RespondentAccountCaseInformationMapper mapper;
    private final RespondentAccountResponseValidator responses;
    private final RespondentAccountAlterationLogger alterationLogger;
    private final EntityManager entityManager;
    private final Clock clock;
    private final RespondentAccountAssociationRepository associations;
    private final MajorCreditorRepository majorCreditors;

    @Transactional
    public VersionedResponse<RespondentAccountUpdateResponse> update(
        Long accountId, String ifMatch, RespondentAccountUpdateRequest request) {
        var rows = repository.findAuthority(accountId);
        var before = rows.stream().findFirst().orElseThrow(RespondentAccountAuthorityUpdater::notFound);

        // 1. Check permission in the stored Business Unit and reject a stale version before accepting a no-op.
        final var user = users.requireAuthorisedUser(before.getBusinessUnitId(), ACCOUNT_MAINTENANCE);
        final long expectedVersion = ifMatchValidator.checkAgainstCurrentVersion(ifMatch, before.getVersionNumber());
        requireValidSnapshot(rows);

        // Amendment history needs the previous Authority name, including when removing the selection.
        if (before.getCentralAuthorityId() != null && before.getCentralAuthorityName() == null) {
            throw new IllegalStateException("Respondent Central Authority relationship is invalid");
        }
        var authority = request.getAuthority();
        Long authorityId = resolveEligibleAuthorityId(authority.getCentralAuthorityId(), before.getBusinessUnitId());
        String remoReference = requirePresentNullableValue(authority.getRemoReference());
        String caReference = requirePresentNullableValue(authority.getCaReference());
        if (Objects.equals(authorityId, before.getCentralAuthorityId())
            && Objects.equals(remoReference, emptyToNull(before.getRemoReference()))
            && Objects.equals(caReference, emptyToNull(before.getCaReference()))) {
            return response(before);
        }

        requireAmendmentMetadata(expectedVersion, user);
        final var writable = repository.findById(accountId).orElseThrow(RespondentAccountAuthorityUpdater::notFound);
        final var occurredAt = clock.instant();

        // 2. Capture the old values, apply this editor's change, then record the values and actor.
        audit.initialise(accountId);
        // Preserve association-before-root ordering for concurrent Authority amendments.
        replaceAuthority(before, authorityId);
        entityManager.flush();
        writable.setRemoReference(remoReference);
        writable.setCaReference(caReference);
        entityManager.flush();
        audit.finalise(accountId, before.getBusinessUnitId(), user.businessUnitUserId());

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
        var rows = repository.findAuthority(accountId);
        requireValidSnapshot(rows);
        return rows.getFirst();
    }

    private VersionedResponse<RespondentAccountUpdateResponse> response(
        RespondentAccountCaseInformationProjection row) {
        var response = mapper.toAuthorityResponse(row);
        responses.validate(response);
        return new VersionedResponse<>(response, row.getVersionNumber());
    }

    private static void requireValidSnapshot(List<RespondentAccountCaseInformationProjection> rows) {
        if (rows.isEmpty()) {
            throw notFound();
        }
        if (rows.size() > 1) {
            throw new IllegalStateException("Respondent case-information relationships are ambiguous");
        }
        // Trust the stored Respondent target; retain the association presence and cardinality checks.
        if (rows.getFirst().getRespondentPartyId() == null) {
            throw notFound();
        }
    }

    private static void requireAmendmentMetadata(long expected, MaintenanceUser user) {
        if (expected == Long.MAX_VALUE || user.businessUnitUserId() == null || user.businessUnitUserId().isBlank()
            || user.businessUnitUserId().length() > 20) {
            throw new IllegalStateException("Respondent account amendment metadata is invalid");
        }
    }

    private static EntityNotFoundException notFound() {
        return new EntityNotFoundException("Respondent account case information not found");
    }

    private Long resolveEligibleAuthorityId(JsonNullable<String> selection, Short businessUnitId) {
        String selected = requirePresentNullableValue(selection);
        if (selected == null) {
            return null;
        }
        final long id;
        try {
            id = Long.parseLong(selected);
        } catch (NumberFormatException exception) {
            throw invalid();
        }
        var authority = majorCreditors.findById(id).orElseThrow(RespondentAccountAuthorityUpdater::invalid);
        if (id <= 0 || !TRUE.equals(authority.getActive()) || !TRUE.equals(authority.getCentralAuthority())
            || !Objects.equals(authority.getBusinessUnitId(), businessUnitId)) {
            throw invalid();
        }
        return id;
    }

    private void replaceAuthority(RespondentAccountCaseInformationProjection before, Long authorityId) {
        if (Objects.equals(authorityId, before.getCentralAuthorityId())) {
            return;
        }
        var current = associations.findCentralAuthorities(before.getRespondentAccountId());
        if (current.size() > 1) {
            throw new IllegalStateException("Central Authority relationship is ambiguous");
        }
        var existing = current.isEmpty() ? null : current.getFirst();
        if (!Objects.equals(before.getAuthorityAssociationId(),
            existing == null ? null : existing.getRespondentAccountPartyId())) {
            throw new ResourceConflictException("Respondent account changed since it was loaded");
        }
        if (authorityId == null) {
            associations.delete(Objects.requireNonNull(existing));
        } else if (existing != null) {
            existing.setAssociatedAccountId(authorityId);
        } else {
            associations.save(RespondentAccountAssociationEntity.builder()
                .respondentAccountId(before.getRespondentAccountId()).associatedAccountId(authorityId)
                .associationType("Central Authority").build());
        }
    }

    private static String requirePresentNullableValue(JsonNullable<String> wrapper) {
        if (wrapper == null || !wrapper.isPresent()) {
            throw invalid();
        }
        return wrapper.orElse(null);
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static OpalApiException invalid() {
        return new OpalApiException(INVALID_REQUEST, "Invalid case-information request");
    }

}
