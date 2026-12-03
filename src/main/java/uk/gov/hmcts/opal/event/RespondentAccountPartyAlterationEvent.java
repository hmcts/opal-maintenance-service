package uk.gov.hmcts.opal.event;

import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent.ParticipantCategory;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record RespondentAccountPartyAlterationEvent(Long userId, String ipAddress, Instant occurredAt,
                                                   String operationId,
                                                   Map<ParticipantCategory, List<Long>> participantIdsByCategory) {
    public RespondentAccountPartyAlterationEvent {
        if (userId == null || userId <= 0 || occurredAt == null || operationId == null || operationId.isBlank()) {
            throw new IllegalArgumentException("Invalid Respondent alteration metadata");
        }
        var copy = new EnumMap<ParticipantCategory, List<Long>>(ParticipantCategory.class);
        Objects.requireNonNull(participantIdsByCategory).forEach((category, ids) -> {
            if (category == null || category == ParticipantCategory.APPLICANT || ids == null
                || ids.stream().anyMatch(id -> id == null || id <= 0)) {
                throw new IllegalArgumentException("Invalid Respondent alteration participants");
            }
            if (!ids.isEmpty()) {
                copy.put(category, ids.stream().distinct().toList());
            }
        });
        participantIdsByCategory = Map.copyOf(copy);
    }
}
