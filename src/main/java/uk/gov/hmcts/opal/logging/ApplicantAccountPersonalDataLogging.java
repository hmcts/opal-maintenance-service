package uk.gov.hmcts.opal.logging;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.hmcts.opal.common.exception.DownstreamServiceUnavailableException;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.common.util.SecurityUtil;
import uk.gov.hmcts.opal.dto.ApplicantAccountData;
import uk.gov.hmcts.opal.event.ApplicantAccountPersonalDataEvent;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.logging.integration.dto.IdentifierType;
import uk.gov.hmcts.opal.logging.integration.dto.ParticipantIdentifier;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;

@Component
@RequiredArgsConstructor
@Slf4j
public class ApplicantAccountPersonalDataLogging {

    private final ApplicationEventPublisher events;
    private final LoggingService loggingService;
    private final Clock clock;

    public void publish(ApplicantAccountData data, ApplicantAccountGetResponse response) {
        var applicant = response.getApplicantAccountParty();
        var party = applicant.getPartyDetails();
        if (party.getIndividualDetails() == null) {
            return;
        }
        Long contactId = null;
        if (applicant.getThirdPartyDetails() != null) {
            var storedId = data.thirdParty().path("third_party_contact_id");
            if (!storedId.isIntegralNumber() || !storedId.canConvertToLong() || storedId.asLong() <= 0) {
                throw new IllegalStateException("Invalid Applicant contact identifier");
            }
            contactId = storedId.asLong();
        }
        var user = SecurityUtil.getOpalJwtAuthenticationTokenForCurrentUser().getUserState();
        events.publishEvent(new ApplicantAccountPersonalDataEvent(Long.valueOf(party.getPartyId()), contactId,
            user.getUserId(), requestIpAddress(), clock.instant()));
    }

    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT, fallbackExecution = false)
    public void onPersonalDataAccess(ApplicantAccountPersonalDataEvent event) {
        var individuals = new ArrayList<ParticipantIdentifier>();
        individuals.add(new ParticipantIdentifier(event.partyId().toString(), ApplicantIdentifierType.RM_PARTY));
        if (event.thirdPartyContactId() != null) {
            individuals.add(new ParticipantIdentifier(event.thirdPartyContactId().toString(),
                ApplicantIdentifierType.RM_THIRD_PARTY_CONTACT));
        }
        var details = PersonalDataProcessingLogDetails.builder()
            .category(PersonalDataProcessingCategory.CONSULTATION)
            .businessIdentifier("View Account Details")
            .createdBy(new ParticipantIdentifier(event.userId().toString(), ApplicantIdentifierType.OPAL_USER_ID))
            .createdAt(event.occurredAt().atOffset(ZoneOffset.UTC))
            .ipAddress(event.ipAddress())
            .individuals(individuals)
            .build();
        boolean accepted;
        try {
            accepted = loggingService.personalDataAccessLogAsync(details);
        } catch (RuntimeException exception) {
            throw loggingFailure();
        }
        if (!accepted) {
            throw loggingFailure();
        }
    }

    private DownstreamServiceUnavailableException loggingFailure() {
        log.error("View Account Details personal data logging submission failed");
        return new DownstreamServiceUnavailableException("The personal data logging queue is currently unavailable");
    }

    private String requestIpAddress() {
        String address = PersonalDataIpAddress.normalize(LogUtil.getIpAddress());
        if (address == null
            && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return PersonalDataIpAddress.normalize(attributes.getRequest().getRemoteAddr());
        }
        return address;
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
