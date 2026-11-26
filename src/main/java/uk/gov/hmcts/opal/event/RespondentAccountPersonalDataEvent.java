package uk.gov.hmcts.opal.event;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public record RespondentAccountPersonalDataEvent(Long userId, String ipAddress, Instant occurredAt,
                                                String operationId,
                                                Map<ParticipantCategory, List<Long>> participantIdsByCategory) {
    public RespondentAccountPersonalDataEvent {
        Map<ParticipantCategory, List<Long>> copy = new EnumMap<>(ParticipantCategory.class);
        participantIdsByCategory.forEach((category, ids) -> {
            List<Long> unique = ids.stream().distinct().toList();
            if (!unique.isEmpty()) {
                copy.put(category, unique);
            }
        });
        participantIdsByCategory = Map.copyOf(copy);
    }

    public enum ParticipantCategory {
        RESPONDENT,
        APPLICANT,
        THIRD_PARTY,
        EMPLOYER
    }
}
