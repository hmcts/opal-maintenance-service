package uk.gov.hmcts.opal.event;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class AccountConsultationEventTest {

    @Test
    void snapshotsAndDeduplicatesMinorCreditorIdentifiersBeforePublication() {
        var category = assertDoesNotThrow(() -> AccountParticipantCategory.valueOf("MINOR_CREDITOR"));
        var ids = new ArrayList<>(List.of(940011L, 940011L, 940012L));
        var groups = new EnumMap<AccountParticipantCategory, List<Long>>(AccountParticipantCategory.class);
        groups.put(category, ids);

        var event = new AccountConsultationEvent(42L, "192.0.2.101",
            Instant.parse("2026-12-09T12:00:00Z"), "minor-creditor-operation", groups);
        ids.clear();
        groups.clear();

        assertThat(event.participantIdsByCategory().get(category)).containsExactly(940011L, 940012L);
        assertThatThrownBy(() -> event.participantIdsByCategory().clear())
            .isInstanceOf(UnsupportedOperationException.class);
        assertThatThrownBy(() -> event.participantIdsByCategory().get(category).clear())
            .isInstanceOf(UnsupportedOperationException.class);
    }
}
