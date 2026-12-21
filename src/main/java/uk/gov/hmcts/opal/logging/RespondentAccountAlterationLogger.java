package uk.gov.hmcts.opal.logging;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.dto.RespondentAccountPartyChanges;
import uk.gov.hmcts.opal.event.RespondentAccountAlterationEvent;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyResponse;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/** Selects the changed personal-data owners and queues immutable metadata for after-commit publication. */
@Component
@RequiredArgsConstructor
public class RespondentAccountAlterationLogger {

    private final ApplicationEventPublisher publisher;

    public void logAlteration(Long previousThirdPartyContactId, RespondentAccountReplacePartyResponse response,
                              RespondentAccountPartyChanges changes, MaintenanceUser user, Instant occurredAt) {
        var participants = participants(previousThirdPartyContactId, response, changes);
        if (!participants.isEmpty()) {
            publisher.publishEvent(new RespondentAccountAlterationEvent(user.userId(), requestIp(user),
                occurredAt, LogUtil.getOrCreateOpalOperationId(), participants,
                RespondentAccountAlterationEvent.Operation.AMEND_RESPONDENT_DETAILS));
        }
    }

    /** The account's case information belongs to its Respondent; linked master records are not amended. */
    public void logCaseInformation(Long partyId, MaintenanceUser user, Instant occurredAt) {
        publisher.publishEvent(new RespondentAccountAlterationEvent(user.userId(), requestIp(user), occurredAt,
            LogUtil.getOrCreateOpalOperationId(), Map.of(ParticipantCategory.RESPONDENT, List.of(partyId)),
            RespondentAccountAlterationEvent.Operation.AMEND_CASE_INFORMATION));
    }

    private static Map<ParticipantCategory, List<Long>> participants(Long previousThirdPartyContactId,
            RespondentAccountReplacePartyResponse response, RespondentAccountPartyChanges changes) {
        var groups = new EnumMap<ParticipantCategory, List<Long>>(ParticipantCategory.class);
        // Other personal information is held on debtor_detail but belongs to the Respondent.
        if (changes.partyChanged() || changes.aliasesChanged() || changes.otherPersonalInformationChanged()) {
            groups.put(ParticipantCategory.RESPONDENT,
                List.of(Long.valueOf(response.getRespondentAccountParty().getPartyId())));
        }
        if (changes.employerChanged()) {
            groups.put(ParticipantCategory.EMPLOYER, List.of(Long.valueOf(response.getDebtorDetailId())));
        }
        if (changes.thirdPartyChanged()) {
            // Removal leaves no contact ID in the saved response, so retain its previous identifier for the log.
            var id = response.getThirdPartyContactId() == null
                ? previousThirdPartyContactId : Long.valueOf(response.getThirdPartyContactId());
            groups.put(ParticipantCategory.THIRD_PARTY, List.of(id));
        }
        return groups;
    }

    private static String requestIp(MaintenanceUser user) {
        return user.ipAddress() == null || user.ipAddress().isBlank()
            ? LogUtil.getCurrentRequest().map(HttpServletRequest::getRemoteAddr).orElse(null)
            : user.ipAddress();
    }
}
