package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;

import java.time.Instant;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class ConsultationLoggerTest {

    @Test
    void noReturnedPersonalDataProducesNoConsultationEvent() {
        var events = new ArrayList<Object>();
        var logger = new ConsultationLogger(events::add);

        logger.logConsultation(900011L,
            new RespondentAccountAtAGlanceResponse(),
            new MaintenanceUser(123L, "synthetic-bu-user", "Synthetic user", "192.0.2.1"),
            Instant.parse("2026-11-24T12:00:00Z"));

        assertThat(events).isEmpty();
    }
}
