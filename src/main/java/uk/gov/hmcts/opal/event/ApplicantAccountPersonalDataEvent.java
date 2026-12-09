package uk.gov.hmcts.opal.event;

import java.time.Instant;
import java.util.Set;

/** Contains live record identifiers only; never the personal values returned by GET. */
public record ApplicantAccountPersonalDataEvent(Long userId, String ipAddress, Instant occurredAt,
                                               Set<Long> partyIds, Set<Long> thirdPartyContactIds) {
    public ApplicantAccountPersonalDataEvent {
        partyIds = Set.copyOf(partyIds);
        thirdPartyContactIds = Set.copyOf(thirdPartyContactIds);
    }
}
