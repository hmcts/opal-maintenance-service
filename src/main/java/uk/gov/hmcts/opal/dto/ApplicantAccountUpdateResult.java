package uk.gov.hmcts.opal.dto;

import java.util.Set;

/** Saved state before version advancement, and identifiers of personal subjects actually changed. */
public record ApplicantAccountUpdateResult(ApplicantAccountUpdateState state, Set<Long> partyIds,
                                           Set<Long> thirdPartyContactIds) {
    public ApplicantAccountUpdateResult {
        partyIds = Set.copyOf(partyIds);
        thirdPartyContactIds = Set.copyOf(thirdPartyContactIds);
    }
}
