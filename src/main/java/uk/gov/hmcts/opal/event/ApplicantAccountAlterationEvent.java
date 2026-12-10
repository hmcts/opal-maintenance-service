package uk.gov.hmcts.opal.event;

import java.time.Instant;
import java.util.Set;

/** Committed-change subjects only; no names, addresses, banking or amendment values. */
public record ApplicantAccountAlterationEvent(Long userId, String ipAddress, Instant occurredAt,
                                             Set<Long> partyIds, Set<Long> thirdPartyContactIds) {
    public ApplicantAccountAlterationEvent {
        partyIds = Set.copyOf(partyIds);
        thirdPartyContactIds = Set.copyOf(thirdPartyContactIds);
    }
}
