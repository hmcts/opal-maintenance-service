package uk.gov.hmcts.opal.event;


import static org.apache.commons.lang3.ObjectUtils.anyNull;
import static uk.gov.hmcts.opal.event.AccountParticipantCategory.APPLICANT;
import static uk.gov.hmcts.opal.event.AccountParticipantCategory.MINOR_CREDITOR;
import static uk.gov.hmcts.opal.event.AccountParticipantCategory.RESPONDENT;
import static uk.gov.hmcts.opal.event.RespondentAccountAlterationEvent.Operation.AMEND_CASE_INFORMATION;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record RespondentAccountAlterationEvent(
    Long userId,
    String ipAddress,
    Instant occurredAt,
    String operationId,
    Map<AccountParticipantCategory, List<Long>> participantIdsByCategory,
    Operation operation) {

    public enum Operation {
        AMEND_RESPONDENT_DETAILS,
        AMEND_CASE_INFORMATION
    }

    public RespondentAccountAlterationEvent {

        // Require the amendment type, actor, timestamp and correlation ID needed to attribute the audit event.
        if (anyNull(operation, userId, occurredAt, operationId) || userId <= 0 || operationId.isBlank()) {
            throw new IllegalArgumentException("Invalid Respondent alteration metadata");
        }

        // Build a separate snapshot so later changes to the caller's map or lists cannot change this event.
        var copy = new EnumMap<AccountParticipantCategory, List<Long>>(AccountParticipantCategory.class);

        Objects.requireNonNull(participantIdsByCategory).forEach((category, ids) -> {
            // Only Respondent, Employer and Third Party groups support these amendments.
            // Case-information amendments allow only the Respondent group; every supplied ID must be positive.
            if (category == null
                || category == APPLICANT
                || category == MINOR_CREDITOR
                || ids == null
                || operation == AMEND_CASE_INFORMATION && category != RESPONDENT
                || ids.stream().anyMatch(id -> id == null || id <= 0)) {

                throw new IllegalArgumentException("Invalid Respondent alteration participants");
            }

            if (!ids.isEmpty()) {
                // Omit empty groups and keep each participant ID once within its group.
                copy.put(category, ids.stream().distinct().toList());
            }
        });

        // Store the immutable snapshot in the record rather than retaining the caller's mutable map.
        participantIdsByCategory = Map.copyOf(copy);
    }
}
