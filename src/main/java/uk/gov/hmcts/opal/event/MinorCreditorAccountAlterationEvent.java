package uk.gov.hmcts.opal.event;

import java.time.Instant;
import java.util.List;

/** Immutable metadata retained until the creditor amendment transaction has committed. */
public record MinorCreditorAccountAlterationEvent(
    Long userId,
    String ipAddress,
    Instant occurredAt,
    String operationId,
    List<Long> partyIds) {

    public MinorCreditorAccountAlterationEvent {
        if (userId == null || userId <= 0 || occurredAt == null || operationId == null || operationId.isBlank()
            || partyIds == null || partyIds.stream().anyMatch(id -> id == null || id <= 0)) {
            throw new IllegalArgumentException("Invalid Minor Creditor alteration metadata");
        }
        // Capture the changed individuals now; later caller changes cannot alter the after-commit event.
        partyIds = partyIds.stream().distinct().toList();
    }
}
