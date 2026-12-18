package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.ZoneOffset;

@Component
@RequiredArgsConstructor
@Slf4j
public class RespondentAccountPersonalDataLoggingListener {

    private final LoggingService loggingService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onPersonalDataAccess(RespondentAccountPersonalDataEvent event) {
        for (ParticipantCategory category : ParticipantCategory.values()) {
            var ids = event.partyIdsByCategory().get(category);
            if (ids == null || ids.isEmpty()) {
                continue;
            }
            String operation = "View Account Details - "
                + (category == ParticipantCategory.RESPONDENT ? "Respondent" : "Applicant");
            PersonalDataProcessingLogDetails details = PersonalDataProcessingLogDetails.builder()
                .category(PersonalDataProcessingCategory.CONSULTATION)
                .businessIdentifier(operation)
                .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC))
                .createdBy(new ParticipantIdentifier(event.userId().toString(), LiveIdentifierType.OPAL_USER_ID))
                .ipAddress(event.ipAddress())
                .individuals(ids.stream()
                    .map(id -> new ParticipantIdentifier(id.toString(), LiveIdentifierType.RM_PARTY_ID)).toList())
                .build();
            try {
                if (!loggingService.personalDataAccessLogAsync(details)) {
                    logFailure(operation, event.operationId());
                }
            } catch (RuntimeException exception) {
                logFailure(operation, event.operationId());
            }
        }
    }

    private static void logFailure(String operation, String operationId) {
        log.error("Personal data logging publication failed: operation={} operation_id={}", operation, operationId);
    }

    private enum LiveIdentifierType implements IdentifierType {
        OPAL_USER_ID,
        RM_PARTY_ID;

        @Override
        public String getType() {
            return name();
        }
    }
}
