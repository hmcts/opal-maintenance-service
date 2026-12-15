package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.event.AccountNoteCreatedEvent;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.ZoneOffset;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class AccountNoteCollectionLoggingListener {

    private final LoggingService logging;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onNoteCreated(AccountNoteCreatedEvent event) {
        try {
            var type = "respondent_accounts".equals(event.associatedRecordType())
                ? NoteIdentifierType.RM_RESPONDENT_ACCOUNT_ID : NoteIdentifierType.RM_CREDITOR_ACCOUNT_ID;
            var details = PersonalDataProcessingLogDetails.builder()
                .businessIdentifier("Add Account Note")
                .category(PersonalDataProcessingCategory.COLLECTION)
                .createdBy(new ParticipantIdentifier(event.userId().toString(), NoteIdentifierType.OPAL_USER_ID))
                .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC))
                .ipAddress(event.ipAddress())
                // The receiving record identifies collected personal data without interpreting free-text names.
                .individuals(List.of(new ParticipantIdentifier(event.accountId().toString(), type)))
                .build();
            if (!logging.personalDataAccessLogAsync(details)) {
                logFailure(event.operationId());
            }
        } catch (RuntimeException exception) {
            // The note has committed. Transport failures must neither change its result nor replay the insert.
            logFailure(event.operationId());
        }
    }

    private static void logFailure(String operationId) {
        log.error("Personal data logging publication failed: operation=Add Account Note result=failure operation_id={}",
            operationId);
    }

    private enum NoteIdentifierType implements IdentifierType {
        OPAL_USER_ID,
        RM_RESPONDENT_ACCOUNT_ID,
        RM_CREDITOR_ACCOUNT_ID;

        @Override
        public String getType() {
            return name();
        }
    }
}
