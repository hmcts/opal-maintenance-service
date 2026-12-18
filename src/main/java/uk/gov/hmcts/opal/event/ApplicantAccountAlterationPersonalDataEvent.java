package uk.gov.hmcts.opal.event;

import java.time.Instant;
import java.util.Set;

/** Identifiers of individuals whose personal data changed in an Applicant save. */
public record ApplicantAccountAlterationPersonalDataEvent(Set<Long> partyIds, Set<Long> contactIds, Long userId,
                                                         String ipAddress, Instant occurredAt, String correlationId) {

    public ApplicantAccountAlterationPersonalDataEvent {
        partyIds = Set.copyOf(partyIds);
        contactIds = Set.copyOf(contactIds);
    }
}
