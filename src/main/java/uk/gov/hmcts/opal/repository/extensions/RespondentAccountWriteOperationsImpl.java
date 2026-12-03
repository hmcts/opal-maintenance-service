package uk.gov.hmcts.opal.repository.extensions;

import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;

@Repository
@RequiredArgsConstructor
public class RespondentAccountWriteOperationsImpl implements RespondentAccountWriteOperations {
    private final EntityManager entityManager;

    @Override
    public int updateAssociatedDetails(Long accountId, Long debtorDetailId, Long thirdPartyContactId) {
        return entityManager.createNativeQuery("""
            UPDATE public.respondent_accounts SET debtor_detail_id=:debtorId, third_party_contact_id=:contactId
            WHERE respondent_account_id=:id
            """).setParameter("id", accountId).setParameter("debtorId", debtorDetailId)
            .setParameter("contactId", thirdPartyContactId).executeUpdate();
    }

    @Override
    public long advanceVersion(RespondentAccountEntity lockedAccount, long expectedVersion) {
        if (!entityManager.contains(lockedAccount)
            || entityManager.getLockMode(lockedAccount) != LockModeType.PESSIMISTIC_WRITE) {
            throw new IllegalStateException("Account version change requires a locked managed account");
        }
        if (expectedVersion < 0 || expectedVersion == Long.MAX_VALUE) {
            throw new IllegalStateException("Account version cannot be advanced");
        }
        long nextVersion = expectedVersion + 1;
        int changed = entityManager.createNativeQuery("""
            UPDATE public.respondent_accounts SET version_number=:nextVersion
            WHERE respondent_account_id=:id AND version_number=:expectedVersion
            """).setParameter("id", lockedAccount.getRespondentAccountId())
            .setParameter("nextVersion", nextVersion).setParameter("expectedVersion", expectedVersion).executeUpdate();
        if (changed != 1) {
            throw new ObjectOptimisticLockingFailureException(RespondentAccountEntity.class,
                lockedAccount.getRespondentAccountId());
        }
        // Hibernate cannot refresh a locked @Immutable/@Version entity. Evict its stale snapshot;
        // PostgreSQL keeps the row lock until commit, and the saved response is read afresh.
        entityManager.detach(lockedAccount);
        return nextVersion;
    }
}
