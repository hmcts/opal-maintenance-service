package uk.gov.hmcts.opal.event;

import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MinorCreditorAccountAlterationEventTest {

    @Test
    void snapshotsAndDeduplicatesIdentifiersBeforeCommit() {
        var ids = new ArrayList<>(List.of(957101L, 957101L));
        var event = new MinorCreditorAccountAlterationEvent(123L, "192.0.2.42", Instant.EPOCH, "test-operation", ids);
        ids.clear();
        assertThat(event.partyIds()).containsExactly(957101L);
        assertThatThrownBy(() -> event.partyIds().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void rejectsUnattributableMetadataWithoutIncludingItsValues() {
        assertThatThrownBy(() -> new MinorCreditorAccountAlterationEvent(123L, "192.0.2.42", Instant.EPOCH,
            "test-operation", List.of(0L))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new MinorCreditorAccountAlterationEvent(0L, "192.0.2.42", Instant.EPOCH,
            "test-operation", List.of(957101L))).isInstanceOf(IllegalArgumentException.class);
    }
}
