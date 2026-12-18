package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.common.exception.DownstreamServiceUnavailableException;
import uk.gov.hmcts.opal.event.DraftCasefileListPersonalDataEvent;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent.Operation;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class DraftCasefilePersonalDataLoggingListener {

    private final LoggingService loggingService;

    @Order(0)
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = false)
    public void onPersonalDataAccess(DraftCasefilePersonalDataEvent event) {
        for (ParticipantCategory category : ParticipantCategory.values()) {
            if (event.participantCategories().contains(category)) {
                send(event, category);
            }
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = false)
    public void onPersonalDataListAccess(DraftCasefileListPersonalDataEvent event) {
        for (ParticipantCategory category : ParticipantCategory.values()) {
            List<Long> draftIds = event.draftIdsByCategory().getOrDefault(category, List.of());
            if (!draftIds.isEmpty()) {
                send(Operation.LIST_VIEW, event.userId(), event.ipAddress(), event.occurredAt(), draftIds, category);
            }
        }
    }

    private void send(DraftCasefilePersonalDataEvent event, ParticipantCategory category) {
        send(event.operation(), event.userId(), event.ipAddress(), event.occurredAt(),
            List.of(event.draftId()), category);
    }

    private void send(Operation operation, Long userId, String ipAddress, Instant occurredAt,
                      List<Long> draftIds, ParticipantCategory category) {
        PersonalDataProcessingLogDetails details = PersonalDataProcessingLogDetails.builder()
            .category(processingCategory(operation))
            .businessIdentifier(operationName(operation, category))
            .createdAt(occurredAt.atOffset(ZoneOffset.UTC))
            .createdBy(new ParticipantIdentifier(userId.toString(), DraftIdentifierType.OPAL_USER_ID))
            .ipAddress(ipAddress)
            .individuals(draftIds.stream()
                .map(id -> new ParticipantIdentifier(id.toString(), DraftIdentifierType.RM_DRAFT_CASEFILE)).toList())
            .build();
        boolean queued;
        try {
            queued = loggingService.personalDataAccessLogAsync(details);
        } catch (RuntimeException exception) {
            throw loggingFailure(category);
        }
        if (!queued) {
            throw loggingFailure(category);
        }
    }

    private static DownstreamServiceUnavailableException loggingFailure(ParticipantCategory category) {
        log.error("Draft Casefile personal data logging failed for role {}", category);
        return new DownstreamServiceUnavailableException("The personal data logging queue is currently unavailable");
    }

    private static PersonalDataProcessingCategory processingCategory(Operation operation) {
        return switch (operation) {
            case SUBMISSION -> PersonalDataProcessingCategory.COLLECTION;
            case RESUBMISSION, APPROVAL, PUBLICATION, REJECTION, DELETION -> PersonalDataProcessingCategory.ALTERATION;
            case VIEW, LIST_VIEW -> PersonalDataProcessingCategory.CONSULTATION;
        };
    }

    private static String operationName(Operation operation, ParticipantCategory category) {
        String action = switch (operation) {
            case SUBMISSION -> "Submit Draft Casefile - ";
            case RESUBMISSION -> "Resubmit Draft Casefile - ";
            case APPROVAL -> "Approve Draft Casefile - ";
            case PUBLICATION -> "Publish Approved Casefile - ";
            case REJECTION -> "Reject Draft Casefile - ";
            case DELETION -> "Delete Draft Casefile - ";
            case VIEW -> "View Draft Casefile - ";
            case LIST_VIEW -> "View Draft Casefiles - ";
        };
        return action + switch (category) {
            case RESPONDENT -> "Respondent";
            case APPLICANT_BENEFICIARY -> "Applicant / Beneficiary";
            case RELATED_PARTIES -> "Related parties";
            case MINOR_CREDITOR -> "Minor Creditor";
        };
    }

    private enum DraftIdentifierType implements IdentifierType {
        OPAL_USER_ID,
        RM_DRAFT_CASEFILE;

        @Override
        public String getType() {
            return name();
        }
    }
}
