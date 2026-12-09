package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.dto.RespondentAccountPartyChanges;
import uk.gov.hmcts.opal.event.RespondentAccountAlterationEvent;
import uk.gov.hmcts.opal.event.AccountParticipantCategory;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyResponse;
import uk.gov.hmcts.opal.mapper.RespondentAccountPartyMapperImpl;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.stored;

class RespondentAccountAlterationLoggerTest {
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final RespondentAccountAlterationLogger logger = new RespondentAccountAlterationLogger(publisher);
    private final MaintenanceUser user = new MaintenanceUser(123L, "BUU-1", "Test user", "192.0.2.1");
    private final Instant occurredAt = Instant.parse("2026-12-02T12:00:00Z");

    @Test
    void selectsChangedGroupsUsingSavedResponseIdentifiers() {
        logger.logAlteration(930401L, response(), new RespondentAccountPartyChanges(true, true, true, true, true),
            user, occurredAt);
        var event = captured();
        assertThat(event.participantIdsByCategory())
            .containsEntry(AccountParticipantCategory.RESPONDENT, List.of(930011L))
            .containsEntry(AccountParticipantCategory.EMPLOYER, List.of(930301L))
            .containsEntry(AccountParticipantCategory.THIRD_PARTY, List.of(930401L)).hasSize(3);
        assertThat(event.userId()).isEqualTo(123L);
        assertThat(event.occurredAt()).isEqualTo(occurredAt);
        assertThat(event.ipAddress()).isEqualTo("192.0.2.1");
    }

    @Test
    void removingContactLogsItsPreviousIdentifier() {
        var response = response();
        response.setThirdPartyContactId(null);
        response.getRespondentAccountParty().setThirdPartyDetails(null);
        logger.logAlteration(930401L, response, new RespondentAccountPartyChanges(false, false, false, false, true),
            user, occurredAt);
        assertThat(captured().participantIdsByCategory())
            .containsOnlyKeys(AccountParticipantCategory.THIRD_PARTY)
            .containsEntry(AccountParticipantCategory.THIRD_PARTY, List.of(930401L));
    }

    @Test
    void otherPersonalInformationBelongsToTheRespondent() {
        logger.logAlteration(930401L, response(), new RespondentAccountPartyChanges(false, false, false, true, false),
            user, occurredAt);
        assertThat(captured().participantIdsByCategory()).containsOnlyKeys(AccountParticipantCategory.RESPONDENT);
    }

    @Test
    void unchangedDataDoesNotQueueAnAlteration() {
        logger.logAlteration(930401L, response(), new RespondentAccountPartyChanges(false, false, false, false, false),
            user, occurredAt);
        verifyNoInteractions(publisher);
    }

    private RespondentAccountAlterationEvent captured() {
        var event = ArgumentCaptor.forClass(RespondentAccountAlterationEvent.class);
        verify(publisher).publishEvent(event.capture());
        return event.getValue();
    }

    private static RespondentAccountReplacePartyResponse response() {
        return new RespondentAccountPartyMapperImpl().toReplacementResponse(stored().rows(),
            LocalDate.parse("2026-12-02"));
    }
}
