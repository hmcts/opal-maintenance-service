package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.event.MinorCreditorAccountAlterationEvent;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class MinorCreditorAccountAlterationLoggerTest {

    @Test
    void selectsTheChangedIndividualAndExcludesOrganisationOnlyChanges() {
        var events = new ArrayList<Object>();
        var logger = new MinorCreditorAccountAlterationLogger(events::add);
        var user = new MaintenanceUser(123L, "caseworker-792", "Caseworker", "192.0.2.42");
        logger.logAlteration(957101L, false, user, Instant.EPOCH);
        assertThat(events).isEmpty();
        logger.logAlteration(957101L, true, user, Instant.EPOCH);
        assertThat(events).hasSize(1);
        var event = (MinorCreditorAccountAlterationEvent) events.getFirst();
        assertThat(event.partyIds()).isEqualTo(List.of(957101L));
        assertThat(event.userId()).isEqualTo(123L);
        assertThat(event.ipAddress()).isEqualTo("192.0.2.42");
        assertThat(event.occurredAt()).isEqualTo(Instant.EPOCH);
        assertThat(event.operationId()).isNotBlank();
    }
}
