package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import uk.gov.hmcts.opal.event.AccountNoteCreatedEvent;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AccountNoteCollectionLoggingListenerTest {

    private final LoggingService logging = mock(LoggingService.class);
    private final AccountNoteCollectionLoggingListener listener = new AccountNoteCollectionLoggingListener(logging);

    @ParameterizedTest
    @CsvSource({"respondent_accounts,RM_RESPONDENT_ACCOUNT_ID", "creditor_accounts,RM_CREDITOR_ACCOUNT_ID"})
    void collectsTheReceivingAccountAndAuthenticatedActor(String physicalType, String identifierType) {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onNoteCreated(event(physicalType));
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(captured.capture());
        var details = captured.getValue();
        assertThat(details.getBusinessIdentifier()).isEqualTo("Add Account Note");
        assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.COLLECTION);
        assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(details.getCreatedAt()).isEqualTo(Instant.EPOCH.atOffset(ZoneOffset.UTC));
        assertThat(details.getIpAddress()).isEqualTo("192.0.2.1");
        assertThat(details.getIndividuals()).singleElement().satisfies(identifier -> {
            assertThat(identifier.getIdentifier()).isEqualTo("958001");
            assertThat(identifier.getType().getType()).isEqualTo(identifierType);
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void publicationFailureCannotEscapeOrLogTransportPayload(boolean throwsException) {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(call -> {
            if (throwsException) {
                throw new IllegalStateException("PRIVATE_NOTE_AND_TOKEN");
            }
            return false;
        });
        var logger = (Logger) LoggerFactory.getLogger(AccountNoteCollectionLoggingListener.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatCode(() -> listener.onNoteCreated(event("creditor_accounts"))).doesNotThrowAnyException();
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getFormattedMessage()).contains("operation_id=test-operation")
                    .doesNotContain("PRIVATE_NOTE_AND_TOKEN", "958001");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private static AccountNoteCreatedEvent event(String physicalType) {
        return new AccountNoteCreatedEvent(958001L, physicalType, 123L, "192.0.2.1", Instant.EPOCH, "test-operation");
    }
}
