package uk.gov.hmcts.opal.logging;

import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.event.MinorCreditorAccountAlterationEvent;

import java.time.Instant;
import java.util.List;

/** Selects the affected individual; bank details belong to the creditor account and its linked Party. */
@Component
@RequiredArgsConstructor
public class MinorCreditorAccountAlterationLogger {

    private final ApplicationEventPublisher publisher;

    public void logAlteration(Long partyId, boolean individualAffected, MaintenanceUser user, Instant occurredAt) {
        if (!individualAffected) {
            return;
        }
        String ip = user.ipAddress() == null || user.ipAddress().isBlank()
            ? LogUtil.getCurrentRequest().map(HttpServletRequest::getRemoteAddr).orElse(null) : user.ipAddress();
        publisher.publishEvent(new MinorCreditorAccountAlterationEvent(user.userId(), ip, occurredAt,
            LogUtil.getOrCreateOpalOperationId(), List.of(partyId)));
    }
}
