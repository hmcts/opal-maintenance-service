package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.common.launchdarkly.FeatureDisabledException;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountUpdateServiceTest {
    private final FeatureToggleApi flags = mock(FeatureToggleApi.class);
    private final ApplicantAccountUpdater updater = mock(ApplicantAccountUpdater.class);
    private final ApplicantAccountUpdateService service =
        new ApplicantAccountUpdateService(flags, new IfMatchValidator(), updater);

    @Test
    void disabledFlagPerformsNoPersistenceWork() {
        assertThatThrownBy(() -> service.updateApplicantAccount("101", "\"7\"", null))
            .isInstanceOf(FeatureDisabledException.class);
        verifyNoInteractions(updater);
    }

    @Test
    void rejectsMalformedIdentifierBeforePersistence() {
        when(flags.isFeatureEnabled(ApplicantAccountService.RELEASE_FLAG, false)).thenReturn(true);
        for (String id : new String[]{"0", "-1", "abc", "01", "9223372036854775808"}) {
            assertThatThrownBy(() -> service.updateApplicantAccount(id, "\"7\"", null))
                .isInstanceOf(OpalApiException.class);
        }
        verifyNoInteractions(updater);
    }

    @Test
    void rejectsMalformedVersionBeforePersistence() {
        when(flags.isFeatureEnabled(ApplicantAccountService.RELEASE_FLAG, false)).thenReturn(true);
        assertThatThrownBy(() -> service.updateApplicantAccount("101", "7", null))
            .isInstanceOf(OpalApiException.class);
        verifyNoInteractions(updater);
    }
}
