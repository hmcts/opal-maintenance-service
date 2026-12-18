package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.event.MinorCreditorAccountAlterationEvent;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.ZoneOffset;

@Component
@RequiredArgsConstructor
@Slf4j
public class MinorCreditorAccountAlterationLoggingListener {

    private final LoggingService logging;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onAlteration(MinorCreditorAccountAlterationEvent event) {
        if (event.partyIds().isEmpty()) {
            return;
        }
        try {
            var details = PersonalDataProcessingLogDetails.builder()
                .category(PersonalDataProcessingCategory.ALTERATION)
                .businessIdentifier("Amend Minor Creditor Details")
                .createdBy(new ParticipantIdentifier(event.userId().toString(), LiveIdentifierType.OPAL_USER_ID))
                .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC))
                .ipAddress(event.ipAddress())
                .individuals(event.partyIds().stream()
                    .map(id -> new ParticipantIdentifier(id.toString(), LiveIdentifierType.RM_PARTY_ID)).toList())
                .build();
            if (!logging.personalDataAccessLogAsync(details)) {
                logFailure(event.operationId());
            }
        } catch (RuntimeException exception) {
            // The save has committed. Neither a private transport payload nor a write replay belongs here.
            logFailure(event.operationId());
        }
    }

    private static void logFailure(String operationId) {
        log.error("Personal data logging publication failed: operation=Amend Minor Creditor Details operation_id={}",
            operationId);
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
