package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.event.ApplicantAccountPersonalDataEvent;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

@Component
@RequiredArgsConstructor
@Slf4j
public class ApplicantAccountPersonalDataLoggingListener {

    private static final String OPERATION = "View Account Details - Applicant";
    private final LoggingService loggingService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onPersonalDataAccess(ApplicantAccountPersonalDataEvent event) {
        List<ParticipantIdentifier> individuals = new ArrayList<>();
        event.partyIds().stream().sorted().forEach(id -> individuals.add(
            new ParticipantIdentifier(id.toString(), LiveIdentifierType.RM_PARTY)));
        event.thirdPartyContactIds().stream().sorted().forEach(id -> individuals.add(
            new ParticipantIdentifier(id.toString(), LiveIdentifierType.RM_THIRD_PARTY_CONTACT)));
        if (individuals.isEmpty()) {
            return;
        }
        var details = PersonalDataProcessingLogDetails.builder()
            .businessIdentifier(OPERATION).category(PersonalDataProcessingCategory.CONSULTATION)
            .createdBy(new ParticipantIdentifier(event.userId().toString(), LiveIdentifierType.OPAL_USER_ID))
            .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC)).ipAddress(event.ipAddress())
            .individuals(individuals).build();
        try {
            if (!loggingService.personalDataAccessLogAsync(details)) {
                failure();
            }
        } catch (RuntimeException exception) {
            // A post-commit transport failure must not change a successful account response.
            failure();
        }
    }

    private static void failure() {
        log.error("Personal data logging failed: operation={}, operationId={}", OPERATION,
            LogUtil.getOrCreateOpalOperationId());
    }

    private enum LiveIdentifierType implements IdentifierType {
        OPAL_USER_ID,
        RM_PARTY,
        RM_THIRD_PARTY_CONTACT;

        @Override
        public String getType() {
            return name();
        }
    }
}
