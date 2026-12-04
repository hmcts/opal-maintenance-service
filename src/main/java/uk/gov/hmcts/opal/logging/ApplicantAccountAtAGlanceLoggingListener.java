package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.event.ApplicantAccountAtAGlancePersonalDataEvent;

@Component
@RequiredArgsConstructor
@Slf4j
public class ApplicantAccountAtAGlanceLoggingListener {
    private final ApplicantAccountAtAGlanceAudit audit;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPersonalDataAccess(ApplicantAccountAtAGlancePersonalDataEvent event) {
        if (event.partyIds().isEmpty()) {
            return;
        }
        try {
            if (audit.record(event)) {
                return;
            }
        } catch (RuntimeException exception) {
            // Provider diagnostics may contain personal values; never attach the exception.
        }
        log.error("Personal data logging failed: operation={}, operationId={}",
            "View Account Details - Applicant At a Glance",
            LogUtil.getOrCreateOpalOperationId());
    }
}
