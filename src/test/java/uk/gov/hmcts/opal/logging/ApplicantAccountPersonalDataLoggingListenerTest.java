package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import uk.gov.hmcts.opal.event.ApplicantAccountPersonalDataEvent;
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

class ApplicantAccountPersonalDataLoggingListenerTest {

    private final LoggingService logging = mock(LoggingService.class);
    private final ApplicantAccountPersonalDataLoggingListener listener =
        new ApplicantAccountPersonalDataLoggingListener(logging);
    private final ApplicantAccountPersonalDataEvent event = new ApplicantAccountPersonalDataEvent(123L,
        "192.0.2.1", Instant.parse("2026-11-27T10:00:00Z"), Set.of(401L), Set.of(706L));

    @Test
    void sendsOneConsultationWithLiveIdentifiersAndRequestMetadata() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(event);
        var captor = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(captor.capture());
        var payload = captor.getValue();
        assertThat(payload.getBusinessIdentifier()).isEqualTo("View Account Details - Applicant");
        assertThat(payload.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
        assertThat(payload.getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(payload.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(payload.getCreatedAt()).isEqualTo(event.occurredAt().atOffset(ZoneOffset.UTC));
        assertThat(payload.getIpAddress()).isEqualTo("192.0.2.1");
        assertThat(payload.getRecipient()).isNull();
        assertThat(payload.getIndividuals())
            .extracting(value -> value.getType().getType() + ":" + value.getIdentifier())
            .containsExactly("RM_PARTY:401", "RM_THIRD_PARTY_CONTACT:706");
    }

    @Test
    void skipsRepresentationsWithNoIdentifiableIndividual() {
        listener.onPersonalDataAccess(new ApplicantAccountPersonalDataEvent(123L, "192.0.2.1",
            event.occurredAt(), Set.of(), Set.of()));
        verifyNoInteractions(logging);
    }

    @Test
    void publisherFailureIsSafeAndContainsNoRawExceptionPayload() {
        Logger logger = (Logger) LoggerFactory.getLogger(ApplicantAccountPersonalDataLoggingListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
            assertThatCode(() -> listener.onPersonalDataAccess(event)).doesNotThrowAnyException();
            when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE"));
            assertThatCode(() -> listener.onPersonalDataAccess(event)).doesNotThrowAnyException();
            assertThat(appender.list).hasSize(2).allSatisfy(entry -> {
                assertThat(entry.getFormattedMessage()).contains("View Account Details - Applicant", "operationId=")
                    .doesNotContain("SYNTHETIC_PRIVATE", "192.0.2.1");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
