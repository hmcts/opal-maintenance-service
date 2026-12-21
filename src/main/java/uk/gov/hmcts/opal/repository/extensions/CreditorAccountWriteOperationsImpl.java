package uk.gov.hmcts.opal.repository.extensions;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;

@Repository
@RequiredArgsConstructor
public class CreditorAccountWriteOperationsImpl implements CreditorAccountWriteOperations {

    private final EntityManager entityManager;

    @Override
    public long advanceVersionIfCurrent(Long accountId, long expectedVersion) {
        if (expectedVersion < 0 || expectedVersion == Long.MAX_VALUE) {
            throw new IllegalStateException("Creditor account version cannot be advanced");
        }
        long nextVersion = expectedVersion + 1;
        int changed = entityManager.createNativeQuery("""
            UPDATE public.creditor_accounts SET version_number=:nextVersion
            WHERE creditor_account_id=:id AND version_number=:expectedVersion
            """).setParameter("id", accountId).setParameter("nextVersion", nextVersion)
            .setParameter("expectedVersion", expectedVersion).executeUpdate();
        if (changed != 1) {
            throw new ObjectOptimisticLockingFailureException(CreditorAccountEntity.class, accountId);
        }
        // Native SQL bypasses managed state. Refresh the one root token used by all creditor amendment routes.
        entityManager.refresh(entityManager.getReference(CreditorAccountEntity.class, accountId));
        return nextVersion;
    }
}
