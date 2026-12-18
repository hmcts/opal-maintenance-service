package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.entity.AliasEntity;
import uk.gov.hmcts.opal.entity.DebtorDetailEntity;
import uk.gov.hmcts.opal.entity.PartyEntity;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;
import uk.gov.hmcts.opal.entity.ThirdPartyContactEntity;
import uk.gov.hmcts.opal.repository.AliasRepository;
import uk.gov.hmcts.opal.repository.DebtorDetailRepository;
import uk.gov.hmcts.opal.repository.PartyRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.repository.ThirdPartyContactRepository;

import java.util.List;

/**
 * Loads and locks the account and existing related records for a respondent amendment.
 * MANDATORY requires an active caller transaction and joins it. That transaction keeps the rows locked throughout
 * validation, saving and auditing, and releases the locks when it commits or rolls back.
 */
@Service
@RequiredArgsConstructor
@Transactional(propagation = Propagation.MANDATORY)
public class RespondentAccountPartyLockService {

    private final RespondentAccountWriteRepository accounts;
    private final PartyRepository parties;
    private final AliasRepository aliases;
    private final DebtorDetailRepository debtors;
    private final ThirdPartyContactRepository contacts;

    /**
     * Locks the owning account before authorisation, relationship checks and related-record locks.
     * This row is the common coordination point for competing amendments, including child-only changes.
     */
    public RespondentAccountEntity lockAccount(Long accountId) {
        return accounts.findLockedById(accountId)
            .orElseThrow(() -> new EntityNotFoundException("Respondent account party not found"));
    }

    /**
     * Call after locking the owning account and checking access, relationship identity and the submitted version.
     * Returns the managed entities that the replacement service can amend within that same transaction.
     */
    public LockedPartyDetails lockPartyDetails(RespondentAccountEntity respondentAccount, Long partyId) {
        // A consistent lock order reduces deadlock risk: Party, aliases, debtor details, then third-party contact.
        final var party = parties.findLockedByPartyId(partyId)
            .orElseThrow(() -> new IllegalStateException("Respondent account party is unavailable"));

        // The repository orders aliases by ID so concurrent replacements also lock individual aliases consistently.
        final var existingAliases = aliases.findLockedByPartyId(partyId);

        // A null account link means there is no existing optional debtor record; the save can create one if required.
        final DebtorDetailEntity existingDebtor;
        if (respondentAccount.getDebtorDetailId() == null) {
            existingDebtor = null;
        } else {
            existingDebtor = debtors.findLockedByDebtorDetailId(respondentAccount.getDebtorDetailId())
                .orElseThrow(() -> new IllegalStateException("Respondent debtor details are unavailable"));
        }

        // Each populated link must resolve to a row; a missing target prevents saving inconsistent stored data.
        final ThirdPartyContactEntity existingThird;
        if (respondentAccount.getThirdPartyContactId() == null) {
            existingThird = null;
        } else {
            existingThird = contacts.findLockedByThirdPartyContactId(respondentAccount.getThirdPartyContactId())
                .orElseThrow(() -> new IllegalStateException("Respondent third-party details are unavailable"));
        }

        return new LockedPartyDetails(party, existingAliases, existingDebtor, existingThird);
    }

    /**
     * Carries the existing managed entities from locking to replacement.
     * The caller's database transaction determines when their locks are released.
     */
    public record LockedPartyDetails(
          PartyEntity party,
          List<AliasEntity> aliases,
          DebtorDetailEntity debtor,
          ThirdPartyContactEntity thirdParty) {
    }
}
