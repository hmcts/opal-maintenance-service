package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.common.util.SecurityUtil;
import uk.gov.hmcts.opal.dto.ApplicantAccountSummaryData;
import uk.gov.hmcts.opal.event.ApplicantAccountSummaryPersonalDataEvent;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceGetResponse;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.LinkedHashSet;

@Component
@RequiredArgsConstructor
@Slf4j
public class ApplicantAccountSummaryPersonalDataLogging {
    private final ApplicationEventPublisher events;
    private final LoggingService loggingService;
    private final Clock clock;

    public void publish(ApplicantAccountSummaryData data, ApplicantAccountAtAGlanceGetResponse response) {
        var ids = new LinkedHashSet<Long>();
        if (response.getRespondentIndividualDetails() != null) {
            ids.add(data.respondentPartyId());
        }
        if (response.getApplicantAccountParty().getPartyDetails().getIndividualDetails() != null) {
            ids.add(data.partyId());
        }
        if (ids.isEmpty()) {
            return;
        }
        var user = SecurityUtil.getOpalJwtAuthenticationTokenForCurrentUser().getUserState();
        String address = PersonalDataIpAddress.normalize(LogUtil.getIpAddress());
        if (address == null
            && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request) {
            address = PersonalDataIpAddress.normalize(request.getRequest().getRemoteAddr());
        }
        events.publishEvent(new ApplicantAccountSummaryPersonalDataEvent(ids, user.getUserId(), address,
            clock.instant(), LogUtil.getOrCreateOpalOperationId()));
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = false)
    public void onPersonalDataAccess(ApplicantAccountSummaryPersonalDataEvent event) {
        if (event.partyIds().isEmpty()) {
            return;
        }
        var details = PersonalDataProcessingLogDetails.builder()
            .category(PersonalDataProcessingCategory.CONSULTATION).businessIdentifier("View Account Details")
            .createdBy(new ParticipantIdentifier(event.userId().toString(), SummaryIdentifierType.OPAL_USER_ID))
            .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC)).ipAddress(event.ipAddress())
            .individuals(event.partyIds().stream().sorted()
                .map(id -> new ParticipantIdentifier(id.toString(), SummaryIdentifierType.RM_PARTY)).toList())
            .build();
        try {
            if (loggingService.personalDataAccessLogAsync(details)) {
                return;
            }
        } catch (RuntimeException exception) {
            // Neither a transport exception nor its payload may change the committed read's HTTP response.
        }
        log.error("Applicant At a Glance Consultation logging submission failed; operation_id={}",
            event.correlationId());
    }

    private enum SummaryIdentifierType implements IdentifierType {
        OPAL_USER_ID,
        RM_PARTY;

        @Override
        public String getType() {
            return name();
        }
    }
}
