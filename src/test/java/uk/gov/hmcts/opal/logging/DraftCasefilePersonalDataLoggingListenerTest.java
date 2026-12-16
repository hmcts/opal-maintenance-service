package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import uk.gov.hmcts.opal.common.exception.DownstreamServiceUnavailableException;
import uk.gov.hmcts.opal.event.DraftCasefileListPersonalDataEvent;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent.Operation;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class DraftCasefilePersonalDataLoggingListenerTest {

    private final LoggingService logging = mock(LoggingService.class);
    private final DraftCasefilePersonalDataLoggingListener listener =
        new DraftCasefilePersonalDataLoggingListener(logging);
    private final DraftCasefilePersonalDataEvent event = new DraftCasefilePersonalDataEvent(Operation.SUBMISSION,
        123L, 99L, "192.0.2.1",
        Instant.parse("2026-10-01T12:00:00.123456789Z"), EnumSet.allOf(ParticipantCategory.class));

    @Test
    void sendsOneCollectionPerCategoryWithIdentifiersAndExactSubmissionInstant() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(event);
        ArgumentCaptor<PersonalDataProcessingLogDetails> payloads =
            ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(4)).personalDataAccessLogAsync(payloads.capture());
        assertThat(payloads.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactly("Submit Draft Casefile - Respondent", "Submit Draft Casefile - Applicant / Beneficiary",
                "Submit Draft Casefile - Related parties", "Submit Draft Casefile - Minor Creditor");
        assertThat(payloads.getAllValues()).allSatisfy(payload -> {
            assertThat(payload.getCategory()).isEqualTo(PersonalDataProcessingCategory.COLLECTION);
            assertThat(payload.getCreatedAt()).isEqualTo(event.occurredAt().atOffset(ZoneOffset.UTC));
            assertThat(payload.getCreatedBy().getIdentifier()).isEqualTo("99");
            assertThat(payload.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(payload.getIpAddress()).isEqualTo("192.0.2.1");
            assertThat(payload.getRecipient()).isNull();
            assertThat(payload.getIndividuals()).singleElement().satisfies(individual -> {
                assertThat(individual.getIdentifier()).isEqualTo("123");
                assertThat(individual.getType().getType()).isEqualTo("RM_DRAFT_CASEFILE");
            });
        });
    }

    @Test
    void sendsOneAlterationPerCategoryWithIdentifiersAndExactResubmissionInstant() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        var resubmission = new DraftCasefilePersonalDataEvent(Operation.RESUBMISSION, event.draftId(),
            event.userId(), event.ipAddress(), event.occurredAt(), event.participantCategories());
        listener.onPersonalDataAccess(resubmission);
        ArgumentCaptor<PersonalDataProcessingLogDetails> payloads =
            ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(4)).personalDataAccessLogAsync(payloads.capture());
        assertThat(payloads.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactly("Resubmit Draft Casefile - Respondent",
                "Resubmit Draft Casefile - Applicant / Beneficiary",
                "Resubmit Draft Casefile - Related parties", "Resubmit Draft Casefile - Minor Creditor");
        assertThat(payloads.getAllValues()).allSatisfy(payload -> {
            assertThat(payload.getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
            assertThat(payload.getCreatedAt()).isEqualTo(event.occurredAt().atOffset(ZoneOffset.UTC));
            assertThat(payload.getCreatedBy().getIdentifier()).isEqualTo("99");
            assertThat(payload.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(payload.getIpAddress()).isEqualTo("192.0.2.1");
            assertThat(payload.getRecipient()).isNull();
            assertThat(payload.getIndividuals()).singleElement().satisfies(individual -> {
                assertThat(individual.getIdentifier()).isEqualTo("123");
                assertThat(individual.getType().getType()).isEqualTo("RM_DRAFT_CASEFILE");
            });
        });
    }

    @Test
    void publicationUsesExactAuditMapping() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        var resubmission = new DraftCasefilePersonalDataEvent(Operation.PUBLICATION, event.draftId(),
            event.userId(), event.ipAddress(), event.occurredAt(), event.participantCategories());
        listener.onPersonalDataAccess(resubmission);
        ArgumentCaptor<PersonalDataProcessingLogDetails> payloads =
            ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(4)).personalDataAccessLogAsync(payloads.capture());
        assertThat(payloads.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactly("Publish Approved Casefile - Respondent",
                "Publish Approved Casefile - Applicant / Beneficiary",
                "Publish Approved Casefile - Related parties", "Publish Approved Casefile - Minor Creditor");
        assertThat(payloads.getAllValues()).allSatisfy(payload -> {
            assertThat(payload.getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
            assertThat(payload.getCreatedAt()).isEqualTo(event.occurredAt().atOffset(ZoneOffset.UTC));
            assertThat(payload.getCreatedBy().getIdentifier()).isEqualTo("99");
            assertThat(payload.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(payload.getIpAddress()).isEqualTo("192.0.2.1");
            assertThat(payload.getRecipient()).isNull();
            assertThat(payload.getIndividuals()).singleElement().satisfies(individual -> {
                assertThat(individual.getIdentifier()).isEqualTo("123");
                assertThat(individual.getType().getType()).isEqualTo("RM_DRAFT_CASEFILE");
            });
        });
    }

    @Test
    void sendsConsultationMetadataOncePerCategory() {
        Instant viewedAt = Instant.parse("2026-10-03T12:00:00Z");
        var viewEvent = new DraftCasefilePersonalDataEvent(Operation.VIEW, 123L, 99L, "192.0.2.1",
            viewedAt, EnumSet.allOf(ParticipantCategory.class));
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(viewEvent);
        ArgumentCaptor<PersonalDataProcessingLogDetails> details =
            ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(4)).personalDataAccessLogAsync(details.capture());
        assertThat(details.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactly("View Draft Casefile - Respondent", "View Draft Casefile - Applicant / Beneficiary",
                "View Draft Casefile - Related parties", "View Draft Casefile - Minor Creditor");
        assertThat(details.getAllValues()).allSatisfy(entry -> {
            assertThat(entry.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
            assertThat(entry.getCreatedAt()).isEqualTo(viewedAt.atOffset(ZoneOffset.UTC));
            assertThat(entry.getCreatedBy().getIdentifier()).isEqualTo("99");
            assertThat(entry.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(entry.getIpAddress()).isEqualTo("192.0.2.1");
            assertThat(entry.getIndividuals()).singleElement().satisfies(identifier -> {
                assertThat(identifier.getIdentifier()).isEqualTo("123");
                assertThat(identifier.getType().getType()).isEqualTo("RM_DRAFT_CASEFILE");
            });
            assertThat(entry.getRecipient()).isNull();
        });
    }

    @ParameterizedTest
    @EnumSource(value = Operation.class,
        names = {"SUBMISSION", "VIEW", "RESUBMISSION", "APPROVAL", "REJECTION", "DELETION", "PUBLICATION"})
    void falseResultsDoNotEscapeOrPreventLaterCategoriesAndDiagnosticsAreSafe(Operation operation) {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        assertSafeFailureDiagnostics(operation);
    }

    @ParameterizedTest
    @EnumSource(value = Operation.class,
        names = {"SUBMISSION", "VIEW", "RESUBMISSION", "APPROVAL", "REJECTION", "DELETION", "PUBLICATION"})
    void exceptionsDoNotEscapeOrPreventLaterCategoriesAndDiagnosticsAreSafe(Operation operation) {
        when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException(
            "SYNTHETIC_CASEFILE SYNTHETIC_NAME SYNTHETIC_BANK 192.0.2.1"));
        assertSafeFailureDiagnostics(operation);
    }

    @ParameterizedTest
    @EnumSource(ParticipantCategory.class)
    void resubmissionLogsOnlyPresentCategory(ParticipantCategory category) {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(new DraftCasefilePersonalDataEvent(Operation.RESUBMISSION, 123L, 99L,
            null, Instant.EPOCH, java.util.Set.of(category)));
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    void emptyResubmissionCategoriesDoNotLog() {
        listener.onPersonalDataAccess(new DraftCasefilePersonalDataEvent(Operation.RESUBMISSION, 123L, 99L,
            null, Instant.EPOCH, java.util.Set.of()));
        org.mockito.Mockito.verifyNoInteractions(logging);
    }

    private void assertSafeFailureDiagnostics(Operation operation) {
        var failedEvent = new DraftCasefilePersonalDataEvent(operation, event.draftId(), event.userId(),
            event.ipAddress(), event.occurredAt(), event.participantCategories());
        Logger logger = (Logger) LoggerFactory.getLogger(DraftCasefilePersonalDataLoggingListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatThrownBy(() -> listener.onPersonalDataAccess(failedEvent))
                .isInstanceOf(DownstreamServiceUnavailableException.class).hasNoCause();
            ArgumentCaptor<PersonalDataProcessingLogDetails> details =
                ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
            verify(logging).personalDataAccessLogAsync(details.capture());
            assertThat(details.getValue().getBusinessIdentifier()).isEqualTo(operationPrefix(operation) + "Respondent");
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getFormattedMessage())
                    .startsWith("Draft Casefile personal data logging failed for role ")
                    .doesNotContain("SYNTHETIC", "192.0.2.1", "123", "99");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"APPROVAL,Approve", "REJECTION,Reject", "DELETION,Delete"})
    void checkerDecisionsUseAlterationAndExactAction(Operation operation, String action) {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        Instant decidedAt = Instant.parse("2026-10-19T10:00:00.123456Z");
        listener.onPersonalDataAccess(new DraftCasefilePersonalDataEvent(operation, 42L, 123L, "192.0.2.1",
            decidedAt, EnumSet.of(ParticipantCategory.RESPONDENT, ParticipantCategory.APPLICANT_BENEFICIARY,
            ParticipantCategory.MINOR_CREDITOR)));
        var payloads = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(3)).personalDataAccessLogAsync(payloads.capture());
        assertThat(payloads.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactly(action + " Draft Casefile - Respondent",
                action + " Draft Casefile - Applicant / Beneficiary",
                action + " Draft Casefile - Minor Creditor");
        assertThat(payloads.getAllValues()).allSatisfy(payload -> {
            assertThat(payload.getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
            assertThat(payload.getCreatedBy().getIdentifier()).isEqualTo("123");
            assertThat(payload.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(payload.getCreatedAt()).isEqualTo(decidedAt.atOffset(ZoneOffset.UTC));
            assertThat(payload.getIpAddress()).isEqualTo("192.0.2.1");
            assertThat(payload.getIndividuals()).singleElement().satisfies(identifier -> {
                assertThat(identifier.getIdentifier()).isEqualTo("42");
                assertThat(identifier.getType().getType()).isEqualTo("RM_DRAFT_CASEFILE");
            });
            assertThat(payload.getRecipient()).isNull();
        });
    }

    private static String operationPrefix(Operation operation) {
        return switch (operation) {
            case SUBMISSION -> "Submit Draft Casefile - ";
            case RESUBMISSION -> "Resubmit Draft Casefile - ";
            case APPROVAL -> "Approve Draft Casefile - ";
            case PUBLICATION -> "Publish Approved Casefile - ";
            case REJECTION -> "Reject Draft Casefile - ";
            case DELETION -> "Delete Draft Casefile - ";
            case VIEW, LIST_VIEW -> "View Draft Casefile - ";
        };
    }

    @Test
    void listsSendOneConsultationPerSnapshotCategoryWithUniqueRecordIdentifiers() {
        Instant viewedAt = Instant.parse("2026-10-05T12:00:00.123456Z");
        var event = new DraftCasefileListPersonalDataEvent(99L, "192.0.2.1", viewedAt, Map.of(
            ParticipantCategory.RESPONDENT, List.of(123L, 123L, 456L),
            ParticipantCategory.APPLICANT_BENEFICIARY, List.of(123L, 456L),
            ParticipantCategory.MINOR_CREDITOR, List.of(456L, 456L)));
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataListAccess(event);
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(3)).personalDataAccessLogAsync(captured.capture());
        assertThat(captured.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactly("View Draft Casefiles - Respondent", "View Draft Casefiles - Applicant / Beneficiary",
                "View Draft Casefiles - Minor Creditor");
        assertThat(captured.getAllValues().getFirst().getIndividuals())
            .extracting(ParticipantIdentifier::getIdentifier).containsExactly("123", "456");
        assertThat(captured.getAllValues().get(2).getIndividuals())
            .extracting(ParticipantIdentifier::getIdentifier).containsExactly("456");
        assertThat(captured.getAllValues()).allSatisfy(details -> {
            assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
            assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("99");
            assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(details.getCreatedAt()).isEqualTo(viewedAt.atOffset(ZoneOffset.UTC));
            assertThat(details.getIpAddress()).isEqualTo("192.0.2.1");
            assertThat(details.getRecipient()).isNull();
            assertThat(details.getIndividuals()).allSatisfy(id ->
                assertThat(id.getType().getType()).isEqualTo("RM_DRAFT_CASEFILE"));
        });
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void listPublisherFailureStopsAuditWithSafeDiagnostics(boolean throwsException) {
        if (throwsException) {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(true).thenThrow(
                new IllegalStateException("SYNTHETIC_PRIVATE_LIST_VALUE"));
        } else {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(true, false);
        }
        var listEvent = new DraftCasefileListPersonalDataEvent(99L, "192.0.2.1", Instant.EPOCH, Map.of(
            ParticipantCategory.RESPONDENT, List.of(123L, 456L),
            ParticipantCategory.APPLICANT_BENEFICIARY, List.of(123L, 456L),
            ParticipantCategory.MINOR_CREDITOR, List.of(456L)));
        Logger logger = (Logger) LoggerFactory.getLogger(DraftCasefilePersonalDataLoggingListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatThrownBy(() -> listener.onPersonalDataListAccess(listEvent))
                .isInstanceOf(DownstreamServiceUnavailableException.class).hasNoCause();
            verify(logging, times(2)).personalDataAccessLogAsync(any());
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getFormattedMessage()).doesNotContain("SYNTHETIC", "192.0.2.1", "123", "99");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }
}
