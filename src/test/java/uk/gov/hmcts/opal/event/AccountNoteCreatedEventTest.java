package uk.gov.hmcts.opal.event;

import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AccountNoteCreatedEventTest {

    @Test
    void rejectsUnusableProcessingMetadataWithoutExposingValues() {
        assertThatThrownBy(() -> new AccountNoteCreatedEvent(958001L, "PRIVATE_NOTE", 123L,
            "192.0.2.1", Instant.EPOCH, "operation")).isInstanceOf(IllegalArgumentException.class)
            .hasMessageNotContaining("PRIVATE_NOTE");
        assertThatThrownBy(() -> new AccountNoteCreatedEvent(0L, "respondent_accounts", 123L,
            "192.0.2.1", Instant.EPOCH, "operation")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AccountNoteCreatedEvent(958001L, "respondent_accounts", null,
            "192.0.2.1", Instant.EPOCH, "operation")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AccountNoteCreatedEvent(958001L, "respondent_accounts", 123L,
            "192.0.2.1", null, "operation")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AccountNoteCreatedEvent(958001L, "respondent_accounts", 123L,
            "192.0.2.1", Instant.EPOCH, " ")).isInstanceOf(IllegalArgumentException.class);
    }
}
