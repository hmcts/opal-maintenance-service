package uk.gov.hmcts.opal.dto;

public record RespondentAccountPartyChanges(boolean partyChanged, boolean aliasesChanged, boolean employerChanged,
                                           boolean otherPersonalInformationChanged, boolean thirdPartyChanged) {
    public boolean changed() {
        return partyChanged || aliasesChanged || debtorChanged() || thirdPartyChanged;
    }

    public boolean debtorChanged() {
        return employerChanged || otherPersonalInformationChanged;
    }
}
