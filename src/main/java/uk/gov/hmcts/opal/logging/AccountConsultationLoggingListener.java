package uk.gov.hmcts.opal.logging;

import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.hmcts.opal.event.AccountConsultationEvent;
import uk.gov.hmcts.opal.event.AccountParticipantCategory;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.ZoneOffset;
import java.util.UUID;

@Component
@RequiredArgsConstructor
@Slf4j
public class AccountConsultationLoggingListener {

    private final LoggingService loggingService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onPersonalDataAccess(AccountConsultationEvent event) {
        if (RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            if ("HEAD".equals(attributes.getRequest().getMethod())) {
                return;
            }
            var response = attributes.getResponse();
            if (response != null) {
                // MVC decides conditional responses after the service transaction has committed.
                // Use its completed HTTP status rather than comparing versions in the service.
                attributes.registerDestructionCallback(getClass().getName() + UUID.randomUUID(), () -> {
                    if (response.getStatus() == HttpServletResponse.SC_OK) {
                        publishConsultations(event);
                    }
                }, RequestAttributes.SCOPE_REQUEST);
                return;
            }
        }
        // Direct service calls have no HTTP response to wait for; the transaction has already committed.
        publishConsultations(event);
    }

    private void publishConsultations(AccountConsultationEvent event) {
        for (AccountParticipantCategory category : AccountParticipantCategory.values()) {
            var ids = event.participantIdsByCategory().get(category);
            if (ids == null || ids.isEmpty()) {
                continue;
            }

            String operation = switch (category) {
                case RESPONDENT -> "View Account Details - Respondent";
                case APPLICANT -> "View Account Details - Applicant";
                case THIRD_PARTY -> "View Account Details - Third Party";
                case EMPLOYER -> "View Account Details - Employer";
                case MINOR_CREDITOR -> "View Account Details - Minor Creditor";
            };

            LiveIdentifierType identifierType = switch (category) {
                case RESPONDENT, APPLICANT, MINOR_CREDITOR -> LiveIdentifierType.RM_PARTY_ID;
                case THIRD_PARTY -> LiveIdentifierType.RM_THIRD_PARTY_CONTACT_ID;
                case EMPLOYER -> LiveIdentifierType.RM_DEBTOR_DETAIL_ID;
            };

            PersonalDataProcessingLogDetails details = PersonalDataProcessingLogDetails.builder()
                .category(PersonalDataProcessingCategory.CONSULTATION)
                .businessIdentifier(operation)
                .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC))
                .createdBy(new ParticipantIdentifier(event.userId().toString(), LiveIdentifierType.OPAL_USER_ID))
                .ipAddress(event.ipAddress())
                .individuals(ids.stream()
                    .map(id -> new ParticipantIdentifier(id.toString(), identifierType)).toList())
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
        RM_PARTY_ID,
        RM_THIRD_PARTY_CONTACT_ID,
        RM_DEBTOR_DETAIL_ID;

        @Override
        public String getType() {
            return name();
        }
    }
}
