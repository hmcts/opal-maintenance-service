package uk.gov.hmcts.opal.event;

import java.time.Instant;

/** Immutable record/actor metadata held until note creation commits; never contains the note's text. */
public record AccountNoteCreatedEvent(
    Long accountId,
    String associatedRecordType,
    Long userId,
    String ipAddress,
    Instant occurredAt,
    String operationId) {

    public AccountNoteCreatedEvent {
        boolean supportedRoot = "respondent_accounts".equals(associatedRecordType)
            || "creditor_accounts".equals(associatedRecordType);
        if (!supportedRoot || accountId == null || accountId <= 0 || userId == null || userId <= 0
            || occurredAt == null || operationId == null || operationId.isBlank()) {
            throw new IllegalArgumentException("Invalid account note processing metadata");
        }
    }
}
