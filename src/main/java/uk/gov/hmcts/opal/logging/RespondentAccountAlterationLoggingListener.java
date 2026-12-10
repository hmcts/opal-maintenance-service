package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.event.RespondentAccountAlterationEvent;
import uk.gov.hmcts.opal.event.RespondentAccountAlterationEvent.Operation;
import uk.gov.hmcts.opal.event.AccountParticipantCategory;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.ZoneOffset;

@Component
@RequiredArgsConstructor
@Slf4j
public class RespondentAccountAlterationLoggingListener {

    private final LoggingService loggingService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onAlteration(RespondentAccountAlterationEvent event) {
        for (AccountParticipantCategory category : AccountParticipantCategory.values()) {
            var ids = event.participantIdsByCategory().get(category);
            if (ids == null || ids.isEmpty()) {
                continue;
            }
            String operation = operationName(event.operation(), category);
            LiveIdentifierType identifierType = identifierType(category);
            try {
                PersonalDataProcessingLogDetails details = PersonalDataProcessingLogDetails.builder()
                    .category(PersonalDataProcessingCategory.ALTERATION)
                    .businessIdentifier(operation)
                    .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC))
                    .createdBy(new ParticipantIdentifier(event.userId().toString(), LiveIdentifierType.OPAL_USER_ID))
                    .ipAddress(event.ipAddress())
                    .individuals(ids.stream()
                        .map(id -> new ParticipantIdentifier(id.toString(), identifierType)).toList())
                    .build();
                if (!loggingService.personalDataAccessLogAsync(details)) {
                    logFailure(operation, event.operationId());
                }
            } catch (RuntimeException exception) {
                logFailure(operation, event.operationId());
            }
        }
    }

    private static String operationName(Operation operation, AccountParticipantCategory category) {
        return switch (operation) {
            case AMEND_CASE_INFORMATION -> "Amend Case Information - Respondent";
            case AMEND_RESPONDENT_DETAILS -> switch (category) {
                    case RESPONDENT -> "Amend Respondent Details - Respondent";
                    case APPLICANT, MINOR_CREDITOR -> throw new IllegalArgumentException("Invalid alteration category");
                    case THIRD_PARTY -> "Amend Respondent Details - Third Party";
                    case EMPLOYER -> "Amend Respondent Details - Employer";
                };
        };
    }

    private static LiveIdentifierType identifierType(AccountParticipantCategory category) {
        return switch (category) {
            case RESPONDENT -> LiveIdentifierType.RM_PARTY_ID;
            case THIRD_PARTY -> LiveIdentifierType.RM_THIRD_PARTY_CONTACT_ID;
            case EMPLOYER -> LiveIdentifierType.RM_DEBTOR_DETAIL_ID;
            case APPLICANT, MINOR_CREDITOR -> throw new IllegalArgumentException("Invalid alteration category");
        };
    }

    private static void logFailure(String operation, String operationId) {
        log.error("Personal data logging publication failed: operation={} operation_id={}", operation, operationId);
    }

    private enum LiveIdentifierType implements IdentifierType {
        OPAL_USER_ID,
        RM_PARTY_ID,
        RM_THIRD_PARTY_CONTACT_ID,
        RM_DEBTOR_DETAIL_ID;

        @Override
        public String getType() {
            return name();
        }
    }
}
