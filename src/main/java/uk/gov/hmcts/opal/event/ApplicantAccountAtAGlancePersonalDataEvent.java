package uk.gov.hmcts.opal.event;

import java.time.Instant;
import java.util.Set;

/** Internal party identities only. Provider identifier types are an adapter responsibility. */
public record ApplicantAccountAtAGlancePersonalDataEvent(Long userId, String ipAddress, Instant occurredAt,
                                                       Set<Long> partyIds) {
    public ApplicantAccountAtAGlancePersonalDataEvent {
        partyIds = Set.copyOf(partyIds);
    }
}
