package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import uk.gov.hmcts.opal.event.ApplicantAccountAlterationEvent;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountAlterationLoggingListenerTest {
    private final LoggingService logging = mock(LoggingService.class);
    private final ApplicantAccountAlterationLoggingListener listener =
        new ApplicantAccountAlterationLoggingListener(logging);

    @Test
    void sendsOneCallWithDistinctTypedSubjectsAndActor() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onAlteration(event(Set.of(401L), Set.of(401L)));
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(capture.capture());
        var details = capture.getValue();
        assertThat(details.getBusinessIdentifier()).isEqualTo("Amend Applicant Details");
        assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
        assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(details.getCreatedAt()).isEqualTo(Instant.EPOCH.atOffset(ZoneOffset.UTC));
        assertThat(details.getIpAddress()).isEqualTo("192.0.2.1");
        assertThat(details.getIndividuals()).extracting(value -> value.getType().getType())
            .containsExactly("RM_PARTY", "RM_THIRD_PARTY_CONTACT");
        assertThat(details.getIndividuals()).extracting(value -> value.getIdentifier()).containsExactly("401", "401");
    }

    @Test
    void skipsEmptyPersonalSubjectSet() {
        listener.onAlteration(event(Set.of(), Set.of()));
        verifyNoInteractions(logging);
    }

    @Test
    void falseAndExceptionTransportResultsDoNotEscape() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(false)
            .thenThrow(new IllegalStateException("Synthetic private diagnostic"));
        assertThatCode(() -> listener.onAlteration(event(Set.of(401L), Set.of()))).doesNotThrowAnyException();
        assertThatCode(() -> listener.onAlteration(event(Set.of(401L), Set.of()))).doesNotThrowAnyException();
    }

    private static ApplicantAccountAlterationEvent event(Set<Long> parties, Set<Long> contacts) {
        return new ApplicantAccountAlterationEvent(123L, "192.0.2.1", Instant.EPOCH, parties, contacts);
    }
}
