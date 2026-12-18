package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountAmendmentAuditTest {
    private final EntityManager entityManager = mock(EntityManager.class);
    private final Query query = mock(Query.class);
    private final AccountAmendmentAudit audit = new AccountAmendmentAudit(entityManager);

    @Test
    void initialisesCreditorSnapshotUsingPathIdentity() {
        prepare();
        audit.initialise(3L);
        var sql = ArgumentCaptor.forClass(String.class);
        verify(entityManager).createNativeQuery(sql.capture());
        assertThat(sql.getValue()).contains("CALL public.p_audit_initialise", "'creditor_accounts'",
            "public.t_associated_record_type_enum");
        verify(query).setParameter("accountId", 3L);
        verify(query).executeUpdate();
    }

    @Test
    void finalisesWithStoredUnitAuthenticatedActorAndAccountDetailsFunction() {
        prepare();
        audit.finalise(3L, (short) 2, new MaintenanceUser(123L, "BUU-1", "Synthetic actor", "192.0.2.1"));
        var sql = ArgumentCaptor.forClass(String.class);
        verify(entityManager).createNativeQuery(sql.capture());
        assertThat(sql.getValue()).contains("CALL public.p_audit_finalise", "'creditor_accounts'", "'ACCOUNT_DETAILS'");
        verify(query).setParameter("accountId", 3L);
        verify(query).setParameter("businessUnitId", (short) 2);
        verify(query).setParameter("amendedBy", "123");
        verify(query).executeUpdate();
    }

    @Test
    void providerFailurePropagatesForTransactionRollback() {
        prepare();
        var failure = new IllegalStateException("Synthetic audit failure");
        when(query.executeUpdate()).thenThrow(failure);
        assertThatThrownBy(() -> audit.initialise(3L)).isSameAs(failure);
    }

    private void prepare() {
        when(entityManager.createNativeQuery(anyString())).thenReturn(query);
        when(query.setParameter(anyString(), any())).thenReturn(query);
    }
}
