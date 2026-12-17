package uk.gov.hmcts.opal.event;

import java.time.Instant;

/** Identifiers for personal details actually returned by the Applicant read. */
public record ApplicantAccountPersonalDataEvent(Long partyId, Long thirdPartyContactId, Long userId,
                                               String ipAddress, Instant occurredAt) {
}
