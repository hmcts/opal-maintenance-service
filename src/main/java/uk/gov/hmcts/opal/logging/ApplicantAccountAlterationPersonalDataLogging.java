package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.event.ApplicantAccountAlterationPersonalDataEvent;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Set;

@Component
@RequiredArgsConstructor
@Slf4j
public class ApplicantAccountAlterationPersonalDataLogging {
    private final ApplicationEventPublisher events;
    private final LoggingService loggingService;
    private final Clock clock;

    public void publish(Set<Long> changedPartyIds, Set<Long> changedContactIds, MaintenanceUser user,
                        String correlationId) {
        if (changedPartyIds.isEmpty() && changedContactIds.isEmpty()) {
            return;
        }
        events.publishEvent(new ApplicantAccountAlterationPersonalDataEvent(changedPartyIds, changedContactIds,
            user.userId(), user.ipAddress(), clock.instant(), correlationId));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onPersonalDataAlteration(ApplicantAccountAlterationPersonalDataEvent event) {
        if (event.partyIds().isEmpty() && event.contactIds().isEmpty()) {
            return;
        }
        var individuals = new ArrayList<ParticipantIdentifier>();
        event.partyIds().stream().sorted().forEach(id -> individuals.add(
            new ParticipantIdentifier(id.toString(), ApplicantIdentifierType.RM_PARTY)));
        event.contactIds().stream().sorted().forEach(id -> individuals.add(
            new ParticipantIdentifier(id.toString(), ApplicantIdentifierType.RM_THIRD_PARTY_CONTACT)));
        var details = PersonalDataProcessingLogDetails.builder()
            .category(PersonalDataProcessingCategory.ALTERATION)
            .businessIdentifier("Amend Applicant Details")
            .createdBy(new ParticipantIdentifier(event.userId().toString(), ApplicantIdentifierType.OPAL_USER_ID))
            .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC)).ipAddress(event.ipAddress())
            .individuals(individuals).build();
        try {
            if (loggingService.personalDataAccessLogAsync(details)) {
                return;
            }
        } catch (RuntimeException exception) {
            // Preserve the committed save and exclude sensitive publisher diagnostics.
        }
        log.error("Amend Applicant Details Alteration logging submission failed; operation_id={}",
            event.correlationId());
    }

    private enum ApplicantIdentifierType implements IdentifierType {
        OPAL_USER_ID,
        RM_PARTY,
        RM_THIRD_PARTY_CONTACT;

        @Override
        public String getType() {
            return name();
        }
    }
}
