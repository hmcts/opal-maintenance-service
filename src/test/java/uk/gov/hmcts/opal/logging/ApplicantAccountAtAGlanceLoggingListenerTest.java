package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import uk.gov.hmcts.opal.event.ApplicantAccountAtAGlancePersonalDataEvent;

import java.time.Instant;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountAtAGlanceLoggingListenerTest {
    private final ApplicantAccountAtAGlanceAudit audit = mock(ApplicantAccountAtAGlanceAudit.class);
    private final ApplicantAccountAtAGlanceLoggingListener listener =
        new ApplicantAccountAtAGlanceLoggingListener(audit);
    private final ApplicantAccountAtAGlancePersonalDataEvent event =
        new ApplicantAccountAtAGlancePersonalDataEvent(123L, "192.0.2.1",
            Instant.parse("2026-06-15T10:00:00Z"), Set.of(401L, 501L));

    @Test
    void forwardsOneImmutableIdentifierOnlyEvent() {
        when(audit.record(event)).thenReturn(true);
        listener.onPersonalDataAccess(event);
        verify(audit).record(event);
        var ids = new HashSet<>(Set.of(401L));
        var copy = new ApplicantAccountAtAGlancePersonalDataEvent(123L, null, event.occurredAt(), ids);
        ids.add(501L);
        assertThat(copy.partyIds()).containsExactly(401L);
    }

    @Test
    void skipsEmptyIndividualSet() {
        listener.onPersonalDataAccess(new ApplicantAccountAtAGlancePersonalDataEvent(123L, null,
            event.occurredAt(), Set.of()));
        verifyNoInteractions(audit);
    }

    @Test
    void falseAndExceptionAreSafeAndDiagnosedWithoutPrivateValues() {
        Logger logger = (Logger) LoggerFactory.getLogger(ApplicantAccountAtAGlanceLoggingListener.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(audit.record(event)).thenReturn(false);
            assertThatCode(() -> listener.onPersonalDataAccess(event)).doesNotThrowAnyException();
            when(audit.record(event)).thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE"));
            assertThatCode(() -> listener.onPersonalDataAccess(event)).doesNotThrowAnyException();
            assertThat(appender.list).hasSize(2).allSatisfy(entry -> {
                assertThat(entry.getFormattedMessage()).contains("Applicant At a Glance", "operationId=")
                    .doesNotContain("SYNTHETIC_PRIVATE", "192.0.2.1");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
