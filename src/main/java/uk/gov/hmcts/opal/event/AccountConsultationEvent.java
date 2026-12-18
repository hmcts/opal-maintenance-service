package uk.gov.hmcts.opal.event;

import java.time.Instant;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

public record AccountConsultationEvent(Long userId, String ipAddress, Instant occurredAt,
                                                String operationId,
                                                Map<AccountParticipantCategory, List<Long>> participantIdsByCategory) {
    public AccountConsultationEvent {
        Map<AccountParticipantCategory, List<Long>> copy = new EnumMap<>(AccountParticipantCategory.class);
        participantIdsByCategory.forEach((category, ids) -> {
            List<Long> unique = ids.stream().distinct().toList();
            if (!unique.isEmpty()) {
                copy.put(category, unique);
            }
        });
        participantIdsByCategory = Map.copyOf(copy);
    }

}
