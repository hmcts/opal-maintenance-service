package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent.ParticipantCategory.RESPONDENT;

class ConsultationLoggerTest {

    private static final MaintenanceUser USER =
        new MaintenanceUser(123L, "synthetic-bu-user", "Synthetic user", "192.0.2.1");
    private static final Instant NOW = Instant.parse("2026-11-24T12:00:00Z");

    private final List<Object> events = new ArrayList<>();
    private final ConsultationLogger logger = new ConsultationLogger(events::add);

    @AfterEach
    void clearLoggingContext() {
        MDC.clear();
    }

    @Test
    void noReturnedPersonalDataProducesNoConsultationEvent() {
        logger.logConsultation(900011L,
            new RespondentAccountAtAGlanceResponse(),
            USER, NOW);

        assertThat(events).isEmpty();
    }

    @Test
    void headerWithoutReturnedPersonalDataHasNoConsultationEvent() {
        logger.logConsultation(new RespondentAccountHeaderResponse().partyId("900011"), USER, NOW);

        assertThat(events).isEmpty();
    }

    @Test
    void headerNameSelectsOnlyThePartyIdReturnedInTheResponse() {
        var response = new RespondentAccountHeaderResponse()
            .respondentAccountId("900001").respondentAccountPartyId("900101").partyId("900011")
            .individualDetails(new RespondentAccountHeaderIndividual().forenames("James").surname("Taylor"));

        logger.logConsultation(response, USER, NOW);

        assertThat(events).singleElement().isInstanceOfSatisfying(RespondentAccountPersonalDataEvent.class, event -> {
            assertThat(event.partyIdsByCategory()).containsOnlyKeys(RESPONDENT)
                .containsEntry(RESPONDENT, List.of(900011L));
            assertThat(event.userId()).isEqualTo(123L);
            assertThat(event.ipAddress()).isEqualTo("192.0.2.1");
            assertThat(event.occurredAt()).isEqualTo(NOW);
            assertThat(event.operationId()).isNotBlank();
        });
    }

    @Test
    void headerPersonalDataWithoutPartyIdFailsBeforePublication() {
        var response = new RespondentAccountHeaderResponse().individualDetails(
            new RespondentAccountHeaderIndividual().forenames("James"));

        assertThatThrownBy(() -> logger.logConsultation(response, USER, NOW))
            .isInstanceOf(IllegalStateException.class);
        assertThat(events).isEmpty();
    }
}
