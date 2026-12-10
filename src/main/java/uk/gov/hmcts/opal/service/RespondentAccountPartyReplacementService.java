package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.dto.RespondentAccountPartyChanges;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.entity.AliasEntity;
import uk.gov.hmcts.opal.entity.DebtorDetailEntity;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;
import uk.gov.hmcts.opal.entity.ThirdPartyContactEntity;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyDetails;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyRequest;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyResponse;
import uk.gov.hmcts.opal.logging.RespondentAccountPartyAlterationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountPartyMapper;
import uk.gov.hmcts.opal.mapper.RespondentAccountPartyReplacementMapper;
import uk.gov.hmcts.opal.repository.AliasRepository;
import uk.gov.hmcts.opal.repository.DebtorDetailRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.repository.ThirdPartyContactRepository;
import uk.gov.hmcts.opal.service.RespondentAccountPartyLockService.LockedPartyDetails;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.validator.RespondentAccountPartyReplacementValidator;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;
import static uk.gov.hmcts.opal.validator.RespondentAccountPartyReplacementValidator.positiveId;




/**
 * Replaces the writable respondent details as one account amendment. The account version protects all related records,
 * and the transaction keeps their updates and audit history atomic.
 */
@Service
@RequiredArgsConstructor
public class RespondentAccountPartyReplacementService {

    private final RespondentAccountWriteRepository accountWriteRepository;
    private final RespondentAccountPartyLockService locks;
    private final AliasRepository aliases;
    private final DebtorDetailRepository debtorDetailRepository;
    private final ThirdPartyContactRepository thirdPartyContactRepository;
    private final RespondentAccountPartyRepository respondentAccountPartyRepository;
    private final RespondentAccountAuditRepository respondentAccountAuditRepository;
    private final RespondentAccountPartyMapper responseMapper;
    private final RespondentAccountPartyReplacementMapper mapper;
    private final RespondentAccountPartyRequestNormalizer normalizer;
    private final RespondentAccountPartyReplacementValidator validator;
    private final RespondentAccountPartyChangeDetector detector;
    private final MaintenanceUserService users;
    private final IfMatchValidator ifMatchValidator;
    private final RespondentAccountResponseValidator responses;
    private final EntityManager entityManager;
    private final RespondentAccountPartyAlterationLogger alterationLogger;
    private final Clock clock;

    /**
     * Coordinates the access checks, complete-form replacement, saved response and alteration logging.
     */
    @Transactional
    public VersionedResponse<RespondentAccountReplacePartyResponse> replaceParty(
          Long respondentAccountId,
          String lastReadEntityVersion,
          RespondentAccountReplacePartyRequest request) {

        // The account lock serialises competing amendments and remains held until this transaction completes.
        var respondentAccount = locks.lockAccount(respondentAccountId);

        // Permission is checked against the account's stored business unit using the authenticated caller.
        final var user = users.requireAuthorisedUser(
              respondentAccount.getBusinessUnitId(),
              ACCOUNT_MAINTENANCE);

        // Resolve this account's sole Respondent and check the Party ID supplied in the form.
        Long partyId = requireRespondentParty(
              respondentAccountId,
              request);

        // Reject stale versions before reading details, including forms whose values are unchanged.
        final long expectedVersion = requireCurrentVersion(respondentAccount, lastReadEntityVersion);

        // Hold the related rows stable while comparing the stored form with the submitted replacement.
        final var lockedDetails = locks.lockPartyDetails(respondentAccount, partyId);
        var before = loadCurrentParty(respondentAccountId);

        // Compare effective values after optional blanks have been normalised and business rules checked.
        var requested = normaliseAndValidate(request.getRespondentAccountParty(), before);
        var changes = detector.compare(before, requested);

        // An unchanged form leaves audit history, the account version and alteration events untouched.
        if (!changes.changed()) {
            return response(before);
        }
        checkSharing(respondentAccountId, before, requested, changes);

        // A real amendment needs room for the next version and a valid BU-specific user ID for its audit record.
        requireAmendmentMetadata(expectedVersion, user);

        // Audit captures the original values, then the flushed changes, before the account version advances.
        Instant occurredAt = clock.instant();
        respondentAccountAuditRepository.initialise(respondentAccountId);
        applyChanges(respondentAccountId, partyId, lockedDetails, requested, changes, occurredAt);

        // Write managed entity changes to the DB so the audit procedure can compare them with its original snapshot.
        entityManager.flush();
        respondentAccountAuditRepository.finalise(
              respondentAccountId,
              respondentAccount.getBusinessUnitId(),
              user.businessUnitUserId());

        // One account version covers the whole amendment, including changes made only to child records.
        long version = accountWriteRepository.advanceVersion(respondentAccount, expectedVersion);

        // A response-validation failure still rolls back the save; the alteration listener runs only after commit.
        var saved = loadSavedParty(respondentAccountId, version);
        var result = response(saved);
        alterationLogger.logAlteration(before.details().getThirdPartyContactId(), result.response(),
            changes, user, occurredAt);
        return result;
    }

    /**
     * Resolves the account's Respondent relationship and checks that the form targets the same Party.
     */
    private Long requireRespondentParty(
          Long accountId,
          RespondentAccountReplacePartyRequest request) {

        var associations = accountWriteRepository.findRespondentAssociations(accountId);

        // Multiple Respondents make the stored target ambiguous; choosing one could amend the wrong Party.
        if (associations.size() > 1) {
            throw new IllegalStateException("Respondent account party is ambiguous");
        }
        if (associations.isEmpty()) {
            throw new EntityNotFoundException("Respondent account party not found");
        }

        Long partyId = associations.getFirst().getPartyId();
        if (!Objects.equals(positiveId(request.getRespondentAccountParty().getPartyId()), partyId)) {
            throw new ResourceConflictException("Respondent account party cannot be replaced in its current state");
        }
        return partyId;
    }

    /**
     * Uses the owning account's DB version to detect a form based on an older state of any related details.
     */
    private long requireCurrentVersion(RespondentAccountEntity root, String ifMatch) {
        if (root.getVersionNumber() == null || root.getVersionNumber() < 0) {
            throw new IllegalStateException("Respondent account has no governing version");
        }

        final long expectedVersion = ifMatchValidator.parseIfMatch(ifMatch);
        if (root.getVersionNumber() != expectedVersion) {
            throw new ResourceConflictException("Respondent account party cannot be replaced in its current state");
        }
        return expectedVersion;
    }

    /**
     * Captures stored projection values for replacement comparison before changing managed entities.
     */
    private RespondentAccountPartyWriteState loadCurrentParty(Long accountId) {
        var rows = respondentAccountPartyRepository.findParty(accountId);
        validator.validateStored(rows);
        return new RespondentAccountPartyWriteState(rows);
    }

    /**
     * Converts optional blank text to null and validates the form against its stored values and identities.
     */
    private RespondentAccountReplacePartyDetails normaliseAndValidate(RespondentAccountReplacePartyDetails input,
          RespondentAccountPartyWriteState before) {
        var requested = normalizer.normalise(input);
        validator.validate(requested, before);
        return requested;
    }

    /**
     * Guards against version overflow and ensures the audit actor ID fits the storage contract.
     */
    private static void requireAmendmentMetadata(long expectedVersion, MaintenanceUser user) {
        if (expectedVersion == Long.MAX_VALUE || user.businessUnitUserId() == null
              || user.businessUnitUserId().isBlank() || user.businessUnitUserId().length() > 20) {
            throw new IllegalStateException("Respondent account amendment metadata is invalid");
        }
    }

    /**
     * Applies only the changed groups, keeping existing child identities and untouched records intact.
     */
    private void applyChanges(
          Long accountId,
          Long partyId,
          LockedPartyDetails lockedDetails,
          RespondentAccountReplacePartyDetails requested,
          RespondentAccountPartyChanges changes,
          Instant occurredAt) {

        // Child-only edits leave the Party timestamp intact; it describes changes to the Party's own fields.
        if (changes.partyChanged()) {
            mapper.replaceParty(requested, lockedDetails.party());
            lockedDetails.party().setLastChangedDate(LocalDateTime.ofInstant(occurredAt, ZoneOffset.UTC));
        }
        if (changes.aliasesChanged()) {
            replaceAliases(requested, lockedDetails.aliases(), partyId);
        }
        var debtor = changes.debtorChanged()
              ? replaceDebtor(requested, lockedDetails.debtor()) : lockedDetails.debtor();
        var third = changes.thirdPartyChanged()
              ? replaceThirdParty(requested, lockedDetails.thirdParty()) : lockedDetails.thirdParty();
        updateAccountLinks(accountId, debtor, third);
    }

    /**
     * Retains the debtor identity while replacing employment and other personal information held on that record.
     */
    private DebtorDetailEntity replaceDebtor(
          RespondentAccountReplacePartyDetails requested,
          DebtorDetailEntity debtor) {

        if (debtor == null) {
            debtor = new DebtorDetailEntity();
        }
        // Clearing employment preserves the debtor row and separately submitted other personal information.
        mapper.replaceDebtor(requested, debtor);
        debtorDetailRepository.save(debtor);
        return debtor;
    }

    /**
     * Updates or creates the linked contact; an explicit null removes the account's link.
     */
    private ThirdPartyContactEntity replaceThirdParty(
          RespondentAccountReplacePartyDetails requested,
          ThirdPartyContactEntity third) {

        if (value(requested.getThirdPartyDetails()) == null) {
            // Unlink the contact without deleting its row: another account may still reference it.
            return null;
        }
        if (third == null) {
            third = new ThirdPartyContactEntity();
        }
        mapper.replaceThirdParty(value(requested.getThirdPartyDetails()), third);
        thirdPartyContactRepository.save(third);
        return third;
    }

    /**
     * Saves child IDs, including newly generated IDs and cleared links, before the audit compares the saved state.
     */
    private void updateAccountLinks(Long accountId, DebtorDetailEntity debtor, ThirdPartyContactEntity third) {
        Long debtorId = debtor == null ? null : debtor.getDebtorDetailId();
        Long thirdId = third == null ? null : third.getThirdPartyContactId();
        if (accountWriteRepository.updateAssociatedDetails(accountId, debtorId, thirdId) != 1) {
            throw new IllegalStateException("Respondent account links could not be updated");
        }
    }

    /**
     * Reads back the saved representation and verifies that it carries the version assigned to this amendment.
     */
    private RespondentAccountPartyWriteState loadSavedParty(Long accountId, long version) {
        var saved = loadCurrentParty(accountId);
        if (!Objects.equals(saved.details().getVersionNumber(), version)) {
            throw new IllegalStateException("Respondent account saved version is invalid");
        }
        return saved;
    }

    /**
     * Maps the saved database rows directly into the PUT response and validates its complete API schema.
     */
    private VersionedResponse<RespondentAccountReplacePartyResponse> response(RespondentAccountPartyWriteState saved) {
        var response = responseMapper.toReplacementResponse(saved.rows(),
            LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
        responses.validate(response);
        return new VersionedResponse<>(response, saved.details().getVersionNumber());
    }

    /**
     * Reconciles the complete alias list: retain submitted IDs, delete removed aliases and create new aliases.
     */
    private void replaceAliases(
          RespondentAccountReplacePartyDetails requested,
          List<AliasEntity> existing,
          Long partyId) {

        var retained = requested.getIndividualDetails().getAliases().stream()
              .filter(alias -> alias.getAliasId() != null)
              .map(alias -> positiveId(alias.getAliasId()))
              .toList();

        // Omission from the complete list means deletion; aliases: [] therefore removes every stored alias.
        existing.stream()
              .filter(alias -> !retained.contains(alias.getAliasId()))
              .forEach(aliases::delete);

        for (var requestedAlias : requested.getIndividualDetails().getAliases()) {
            // Validation has checked ownership. Reuse identified entities so retained aliases keep their IDs.
            var target = requestedAlias.getAliasId() == null ? new AliasEntity() : existing.stream()
                  .filter(alias -> alias.getAliasId().equals(positiveId(requestedAlias.getAliasId())))
                  .findFirst().orElseThrow(() -> new IllegalStateException("Respondent alias is unavailable"));

            mapper.replaceAlias(requestedAlias, target);
            target.setPartyId(partyId);
            aliases.save(target);
        }
    }

    /**
     * Prevents an amendment from changing personal details that another account also references.
     */
    private void checkSharing(
          Long accountId,
          RespondentAccountPartyWriteState before,
          RespondentAccountReplacePartyDetails request,
          RespondentAccountPartyChanges changes) {

        var stored = before.details();
        // A third-party removal changes only this account's link, so it can safely unlink a shared contact.
        if (((changes.partyChanged() || changes.aliasesChanged())
              && accountWriteRepository.hasOtherPartyReferences(accountId, stored.getPartyId()))
              || (changes.debtorChanged() && stored.getDebtorDetailId() != null
              && accountWriteRepository.hasOtherDebtorReferences(accountId, stored.getDebtorDetailId()))
              || (changes.thirdPartyChanged() && value(request.getThirdPartyDetails()) != null
              && stored.getThirdPartyContactId() != null
              && accountWriteRepository.hasOtherThirdPartyReferences(accountId, stored.getThirdPartyContactId()))) {
            throw new ResourceConflictException("Respondent account party cannot be replaced in its current state");
        }
    }

    private static <T> T value(JsonNullable<T> wrapper) {
        return wrapper == null ? null : wrapper.orElse(null);
    }
}
