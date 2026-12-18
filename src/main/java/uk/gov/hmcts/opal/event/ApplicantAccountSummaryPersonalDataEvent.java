package uk.gov.hmcts.opal.event;

import java.time.Instant;
import java.util.Set;

/** Immutable identifiers and processing metadata; no personal field values cross the transaction boundary. */
public record ApplicantAccountSummaryPersonalDataEvent(Set<Long> partyIds, Long userId, String ipAddress,
                                                      Instant occurredAt, String correlationId) {
    public ApplicantAccountSummaryPersonalDataEvent {
        partyIds = Set.copyOf(partyIds);
    }
}
