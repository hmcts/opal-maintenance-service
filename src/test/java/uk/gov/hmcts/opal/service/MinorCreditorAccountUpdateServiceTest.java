package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.Test;
import org.springframework.dao.QueryTimeoutException;
import uk.gov.hmcts.opal.exception.CreditorAccountAuditException;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateFixture.request;

class MinorCreditorAccountUpdateServiceTest {

    private final MinorCreditorAccountUpdater updater = mock(MinorCreditorAccountUpdater.class);
    private final CreditorAccountRepository accounts = mock(CreditorAccountRepository.class);
    private final MinorCreditorAccountUpdateService service =
        new MinorCreditorAccountUpdateService(updater, accounts, new IfMatchValidator());

    @Test
    void changedVersionClassifiesAnAuditFailureAfterRollback() throws Exception {
        when(updater.update(eq(957001L), eq("\"7\""), any()))
            .thenThrow(new CreditorAccountAuditException("Creditor audit failed"));
        when(accounts.findVersionNumber(957001L)).thenReturn(Optional.of(8L));
        var request = request();
        assertThatThrownBy(() -> service.update(957001L, "\"7\"", request))
            .isInstanceOf(ResourceConflictException.class);
    }

    @Test
    void unchangedOrUnavailableVersionDoesNotHideTheOriginalAuditFailure() throws Exception {
        var original = new CreditorAccountAuditException("Creditor audit failed");
        when(updater.update(eq(957001L), eq("\"7\""), any())).thenThrow(original);
        when(accounts.findVersionNumber(957001L)).thenReturn(Optional.of(7L));
        var request = request();
        assertThatThrownBy(() -> service.update(957001L, "\"7\"", request)).isSameAs(original);
        when(accounts.findVersionNumber(957001L)).thenThrow(new QueryTimeoutException("Safe classification timeout"));
        assertThatThrownBy(() -> service.update(957001L, "\"7\"", request)).isSameAs(original);
    }
}
