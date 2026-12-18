package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.repository.ApplicantAccountAmendmentRepository;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.mapper.ApplicantAccountMapper;
import uk.gov.hmcts.opal.logging.ApplicantAccountAlterationPersonalDataLogging;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountAmendmentServiceTest {
    private final ApplicantAccountAmendmentRepository mutations = mock(ApplicantAccountAmendmentRepository.class);
    private final MaintenanceUserService users = mock(MaintenanceUserService.class);
    private final AccountAmendmentAudit audit = mock(AccountAmendmentAudit.class);
    private final ApplicantAccountAlterationPersonalDataLogging logging =
        mock(ApplicantAccountAlterationPersonalDataLogging.class);
    private final ApplicantAccountAmendmentService service = new ApplicantAccountAmendmentService(mutations,
        mock(ApplicantAccountRepository.class), users, mock(ApplicantAccountAccess.class),
        mock(ApplicantAccountMapper.class), audit, logging, new IfMatchValidator(), Clock.systemUTC());

    @Test
    void missingAccountNeverAuditsOrLogs() {
        when(mutations.lockAccount(3L)).thenReturn(null);
        assertThatThrownBy(() -> service.update(3L, "\"7\"", JsonMapper.builder().build().createObjectNode()))
            .isInstanceOf(ApplicantAccountNotFoundException.class);
        verifyNoInteractions(audit, logging);
    }

    @Test
    void staleVersionChecksStoredOwningUnitAndNeverMutates() {
        when(mutations.lockAccount(3L)).thenReturn(new ApplicantAccountAmendmentRepository.AccountLock(
            (short) 2, 8L));
        assertThatThrownBy(() -> service.update(3L, "\"7\"", JsonMapper.builder().build().createObjectNode()))
            .isInstanceOf(ResourceConflictException.class);
        verify(users).requireAuthorisedUser((short) 2, MaintenancePermission.ACCOUNT_MAINTENANCE);
        verifyNoInteractions(audit, logging);
    }
}
