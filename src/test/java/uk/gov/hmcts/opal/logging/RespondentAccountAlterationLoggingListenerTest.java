package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import uk.gov.hmcts.opal.event.RespondentAccountAlterationEvent;
import uk.gov.hmcts.opal.event.AccountParticipantCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class RespondentAccountAlterationLoggingListenerTest {
    private final LoggingService logging = mock(LoggingService.class);
    private final RespondentAccountAlterationLoggingListener listener =
        new RespondentAccountAlterationLoggingListener(logging);

    @Test
    void logsAlterationWithDistinctTypedIdsAndCopiesItsInput() {
        var ids = new ArrayList<>(List.of(930011L, 930011L));
        var groups = new EnumMap<AccountParticipantCategory, List<Long>>(AccountParticipantCategory.class);
        groups.put(AccountParticipantCategory.RESPONDENT, ids);
        groups.put(AccountParticipantCategory.EMPLOYER, List.of(930301L));
        groups.put(AccountParticipantCategory.THIRD_PARTY, List.of(930401L));
        final var event = event(groups);
        ids.clear();
        groups.clear();
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onAlteration(event);
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(3)).personalDataAccessLogAsync(capture.capture());
        assertThat(capture.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactly("Amend Respondent Details - Respondent", "Amend Respondent Details - Third Party",
                "Amend Respondent Details - Employer");
        assertThat(capture.getAllValues()).extracting(details ->
            details.getIndividuals().getFirst().getType().getType())
            .containsExactly("RM_PARTY_ID", "RM_THIRD_PARTY_CONTACT_ID", "RM_DEBTOR_DETAIL_ID");
        assertThat(capture.getAllValues()).extracting(details -> details.getIndividuals().getFirst().getIdentifier())
            .containsExactly("930011", "930401", "930301");
        assertThat(capture.getAllValues()).allSatisfy(details -> {
            assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
            assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("123");
            assertThat(details.getIndividuals()).hasSize(1);
        });
        assertThatThrownBy(() -> event.participantIdsByCategory().clear())
            .isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void failedPublicationDoesNotPropagateOrLogPersonalData(boolean throwsException) {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(invocation -> {
            if (throwsException) {
                throw new IllegalStateException("PRIVATE_PAYLOAD_MUST_NOT_APPEAR");
            }
            return false;
        });
        var logger = (Logger) LoggerFactory.getLogger(RespondentAccountAlterationLoggingListener.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatCode(() -> listener.onAlteration(event(Map.of(
                AccountParticipantCategory.RESPONDENT, List.of(930011L),
                AccountParticipantCategory.EMPLOYER, List.of(930301L))))).doesNotThrowAnyException();
            verify(logging, times(2)).personalDataAccessLogAsync(any());
            assertThat(appender.list).hasSize(2).allSatisfy(entry -> {
                assertThat(entry.getFormattedMessage()).contains("operation_id=test-operation")
                    .doesNotContain("PRIVATE_PAYLOAD", "930011", "930301");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void rejectsApplicantAndInvalidIdentifiersBeforeCommit() {
        assertThatThrownBy(() -> event(Map.of(AccountParticipantCategory.APPLICANT, List.of(930011L))))
            .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> event(Map.of(AccountParticipantCategory.RESPONDENT, List.of(0L))))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private static RespondentAccountAlterationEvent event(Map<AccountParticipantCategory, List<Long>> groups) {
        return new RespondentAccountAlterationEvent(123L, "192.0.2.1",
            Instant.parse("2026-11-30T12:00:00Z"), "test-operation", groups,
            RespondentAccountAlterationEvent.Operation.AMEND_RESPONDENT_DETAILS);
    }

    @Test
    void caseInformationHasOneRespondentOperationAndRejectsUnchangedLinkedOwners() {
        var event = new RespondentAccountAlterationEvent(123L, "192.0.2.1",
            Instant.parse("2026-12-03T12:00:00Z"), "test-case-operation",
            Map.of(AccountParticipantCategory.RESPONDENT, List.of(930011L, 930011L)),
            RespondentAccountAlterationEvent.Operation.AMEND_CASE_INFORMATION);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onAlteration(event);
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(capture.capture());
        assertThat(capture.getValue().getBusinessIdentifier()).isEqualTo("Amend Case Information - Respondent");
        assertThat(capture.getValue().getIndividuals()).hasSize(1);
        assertThatThrownBy(() -> new RespondentAccountAlterationEvent(123L, "192.0.2.1", Instant.now(),
            "test-case-operation", Map.of(AccountParticipantCategory.EMPLOYER, List.of(930301L)),
            RespondentAccountAlterationEvent.Operation.AMEND_CASE_INFORMATION))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
