package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import uk.gov.hmcts.opal.event.ApplicantAccountSummaryPersonalDataEvent;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Clock;
import java.time.Instant;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountSummaryPersonalDataLoggingTest {
    private final LoggingService transport = mock(LoggingService.class);
    private final ApplicantAccountSummaryPersonalDataLogging logging = new ApplicantAccountSummaryPersonalDataLogging(
        mock(ApplicationEventPublisher.class), transport, Clock.systemUTC());

    @Test
    void onePayloadContainsOnlyDistinctPartyIdentifiersAndMetadata() {
        when(transport.personalDataAccessLogAsync(any())).thenReturn(true);
        logging.onPersonalDataAccess(event(Set.of(4L, 5L)));
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(transport).personalDataAccessLogAsync(captured.capture());
        var details = captured.getValue();
        assertThat(details.getBusinessIdentifier()).isEqualTo("View Account Details");
        assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
        assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(details.getCreatedAt().toInstant()).isEqualTo(Instant.parse("2026-12-17T12:00:00Z"));
        assertThat(details.getIpAddress()).isEqualTo("192.0.2.1");
        assertThat(details.getIndividuals()).extracting(i -> i.getType().getType() + ":" + i.getIdentifier())
            .containsExactlyInAnyOrder("RM_PARTY:4", "RM_PARTY:5");
    }

    @Test
    void emptySubjectsDoNotCallTransport() {
        logging.onPersonalDataAccess(event(Set.of()));
        verifyNoInteractions(transport);
    }

    @Test
    void transportRejectionAndExceptionDoNotEscape() {
        when(transport.personalDataAccessLogAsync(any())).thenReturn(false);
        assertThatCode(() -> logging.onPersonalDataAccess(event(Set.of(4L)))).doesNotThrowAnyException();
        when(transport.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("PRIVATE_TRANSPORT"));
        assertThatCode(() -> logging.onPersonalDataAccess(event(Set.of(4L)))).doesNotThrowAnyException();
    }

    private static ApplicantAccountSummaryPersonalDataEvent event(Set<Long> ids) {
        return new ApplicantAccountSummaryPersonalDataEvent(ids, 123L, "192.0.2.1",
            Instant.parse("2026-12-17T12:00:00Z"), "synthetic-correlation");
    }
}
