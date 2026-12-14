package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import uk.gov.hmcts.opal.event.MinorCreditorAccountAlterationEvent;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MinorCreditorAccountAlterationLoggingListenerTest {

    private final LoggingService logging = mock(LoggingService.class);
    private final MinorCreditorAccountAlterationLoggingListener listener =
        new MinorCreditorAccountAlterationLoggingListener(logging);

    @Test
    void publishesOneAlterationWithTypedIdentifiersAndUtcMetadata() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onAlteration(event());
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(captured.capture());
        var details = captured.getValue();
        assertThat(details.getBusinessIdentifier()).isEqualTo("Amend Minor Creditor Details");
        assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
        assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(details.getCreatedAt()).isEqualTo(Instant.EPOCH.atOffset(ZoneOffset.UTC));
        assertThat(details.getIpAddress()).isEqualTo("192.0.2.42");
        assertThat(details.getIndividuals()).hasSize(1);
        assertThat(details.getIndividuals().getFirst().getType().getType()).isEqualTo("RM_PARTY_ID");
        assertThat(details.getIndividuals().getFirst().getIdentifier()).isEqualTo("957101");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void publicationFailureCannotEscapeOrLeakTheTransportPayload(boolean throwsException) {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(invocation -> {
            if (throwsException) {
                throw new IllegalStateException("SYNTHETIC_PRIVATE_BANK_PAYLOAD");
            }
            return false;
        });
        var logger = (Logger) LoggerFactory.getLogger(MinorCreditorAccountAlterationLoggingListener.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatCode(() -> listener.onAlteration(event())).doesNotThrowAnyException();
            assertThat(appender.list).hasSize(1).allSatisfy(entry -> {
                assertThat(entry.getFormattedMessage()).contains("operation_id=test-operation")
                    .doesNotContain("SYNTHETIC_PRIVATE_BANK_PAYLOAD", "957101");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private static MinorCreditorAccountAlterationEvent event() {
        return new MinorCreditorAccountAlterationEvent(123L, "192.0.2.42", Instant.EPOCH,
            "test-operation", List.of(957101L, 957101L));
    }
}
