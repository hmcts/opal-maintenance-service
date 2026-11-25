package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.generated.model.RespondentAccountApplicantIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountApplicantSummary;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountSummaryParty;

import java.time.Instant;
import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class ConsultationLoggerTest {

    @Test
    void noReturnedPersonalDataProducesNoConsultationEvent() {
        var events = new ArrayList<Object>();
        var logger = new ConsultationLogger(events::add);
        var response = new RespondentAccountAtAGlanceResponse()
            .individualDetails(new RespondentAccountSummaryIndividual().forenames(null))
            .applicantAccountParty(new RespondentAccountApplicantSummary().partyDetails(
                new RespondentAccountSummaryParty().organisation(false)
                    .individualDetails(new RespondentAccountApplicantIndividual().forenames(null))));

        logger.logConsultation(900011L,
            response,
            new MaintenanceUser(123L, "synthetic-bu-user", "Synthetic user", "192.0.2.1"),
            Instant.parse("2026-11-24T12:00:00Z"));

        assertThat(events).isEmpty();
    }
}
