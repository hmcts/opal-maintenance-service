package uk.gov.hmcts.opal.event;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import uk.gov.hmcts.opal.event.RespondentAccountAlterationEvent.Operation;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;

class RespondentAccountAlterationEventTest {

    @ParameterizedTest
    @EnumSource(Operation.class)
    void minorCreditorCategoryDoesNotExpandRespondentAmendments(Operation operation) {
        var category = assertDoesNotThrow(() -> AccountParticipantCategory.valueOf("MINOR_CREDITOR"));

        assertThatThrownBy(() -> event(category, operation)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(value = AccountParticipantCategory.class, names = {"RESPONDENT", "THIRD_PARTY", "EMPLOYER"})
    void retainsExistingRespondentDetailsCategories(AccountParticipantCategory category) {
        var event = event(category, Operation.AMEND_RESPONDENT_DETAILS);

        assertThat(event.participantIdsByCategory().get(category)).containsExactly(940011L);
    }

    private static RespondentAccountAlterationEvent event(AccountParticipantCategory category, Operation operation) {
        return new RespondentAccountAlterationEvent(42L, "192.0.2.101",
            Instant.parse("2026-12-09T12:00:00Z"), "minor-creditor-operation",
            Map.of(category, List.of(940011L)), operation);
    }
}
