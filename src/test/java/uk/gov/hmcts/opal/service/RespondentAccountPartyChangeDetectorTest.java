package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.stored;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.typedRequest;

class RespondentAccountPartyChangeDetectorTest {
    private final RespondentAccountPartyChangeDetector detector = new RespondentAccountPartyChangeDetector();

    @Test
    void unchangedFullFormIsANoOp() {
        assertThat(detector.compare(stored(), typedRequest().getRespondentAccountParty()).changed()).isFalse();
    }

    @Test
    void selectsOnlyActualChangedGroups() {
        var request = typedRequest().getRespondentAccountParty();
        request.getIndividualDetails().getAliases().getFirst().setSurname("Wilson");
        var changes = detector.compare(stored(), request);
        assertThat(changes.aliasesChanged()).isTrue();
        assertThat(changes.partyChanged()).isFalse();
        assertThat(changes.debtorChanged()).isFalse();
        assertThat(changes.thirdPartyChanged()).isFalse();
        request.getIndividualDetails().setOtherPersonalInformation("Requires large print correspondence.");
        changes = detector.compare(stored(), request);
        assertThat(changes.otherPersonalInformationChanged()).isTrue();
        assertThat(changes.employerChanged()).isFalse();
        assertThat(changes.debtorChanged()).isTrue();
        request.getIndividualDetails().setSurname("Wilson");
        request.employmentDetails(null);
        request.thirdPartyDetails(null);
        changes = detector.compare(stored(), request);
        assertThat(changes.partyChanged()).isTrue();
        assertThat(changes.employerChanged()).isTrue();
        assertThat(changes.thirdPartyChanged()).isTrue();
    }

    @Test
    void nullAndAllNullContactHaveTheSameEffectiveValuesAndBlankTextIsNormalised() {
        var request = typedRequest().getRespondentAccountParty();
        request.contactDetails(null);
        var absent = detector.compare(stored(), request);
        request.contactDetails(new uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyContact()
            .primaryEmailAddress(null).secondaryEmailAddress(null)
            .mainTelephoneNumber(null).otherTelephoneNumber(null));
        assertThat(detector.compare(stored(), request)).isEqualTo(absent);
        request = typedRequest().getRespondentAccountParty();
        request.getAddressDetails().addressLine5("  ");
        assertThat(detector.compare(stored(), new RespondentAccountPartyRequestNormalizer()
            .normalise(request)).changed()).isFalse();
    }
}
