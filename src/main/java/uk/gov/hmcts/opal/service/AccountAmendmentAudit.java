package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;

/** Consumer of the separately delivered database audit contract; owns no transaction. */
@Component
@RequiredArgsConstructor
public class AccountAmendmentAudit {
    private final EntityManager entityManager;

    public void initialise(long accountId) {
        entityManager.createNativeQuery("""
            CALL public.p_audit_initialise(:accountId,
                CAST('creditor_accounts' AS public.t_associated_record_type_enum))
            """).setParameter("accountId", accountId).executeUpdate();
    }

    public void finalise(long accountId, short businessUnitId, MaintenanceUser user) {
        entityManager.createNativeQuery("""
            CALL public.p_audit_finalise(:accountId, CAST('creditor_accounts' AS public.t_associated_record_type_enum),
                :businessUnitId, :amendedBy, 'ACCOUNT_DETAILS')
            """).setParameter("accountId", accountId).setParameter("businessUnitId", businessUnitId)
            .setParameter("amendedBy", user.userId().toString()).executeUpdate();
    }
}
