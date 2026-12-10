package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.event.ApplicantAccountAlterationEvent;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.ZoneOffset;
import java.util.ArrayList;

/** Consumer support for RM identifier types must be delivered before enabling a real DB adapter. */
@Component
@RequiredArgsConstructor
@Slf4j
public class ApplicantAccountAlterationLoggingListener {
    private static final String OPERATION = "Amend Applicant Details";
    private final LoggingService logging;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onAlteration(ApplicantAccountAlterationEvent event) {
        var individuals = new ArrayList<ParticipantIdentifier>();
        event.partyIds().stream().sorted().forEach(id -> individuals.add(
            new ParticipantIdentifier(id.toString(), LiveIdentifierType.RM_PARTY)));
        event.thirdPartyContactIds().stream().sorted().forEach(id -> individuals.add(
            new ParticipantIdentifier(id.toString(), LiveIdentifierType.RM_THIRD_PARTY_CONTACT)));
        if (individuals.isEmpty()) {
            return;
        }
        var details = PersonalDataProcessingLogDetails.builder().businessIdentifier(OPERATION)
            .category(PersonalDataProcessingCategory.ALTERATION)
            .createdBy(new ParticipantIdentifier(event.userId().toString(), LiveIdentifierType.OPAL_USER_ID))
            .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC)).ipAddress(event.ipAddress())
            .individuals(individuals).build();
        try {
            if (logging.personalDataAccessLogAsync(details)) {
                return;
            }
        } catch (RuntimeException exception) {
            // Transport diagnostics may contain personal values; preserve the committed HTTP outcome.
        }
        log.error("Personal data logging failed: operation={}, operationId={}", OPERATION,
            LogUtil.getOrCreateOpalOperationId());
    }

    private enum LiveIdentifierType implements IdentifierType {
        OPAL_USER_ID, RM_PARTY, RM_THIRD_PARTY_CONTACT;

        @Override
        public String getType() {
            return name();
        }
    }
}
