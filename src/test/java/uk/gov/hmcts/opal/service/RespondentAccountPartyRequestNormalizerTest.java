package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.typedRequest;

class RespondentAccountPartyRequestNormalizerTest {
    private final RespondentAccountPartyRequestNormalizer normalizer = new RespondentAccountPartyRequestNormalizer();

    @Test
    void normalisesOnlyOptionalBlankTextAndDoesNotMutateTheRequest() {
        var request = typedRequest().getRespondentAccountParty();
        request.getIndividualDetails().setTitle("   ");
        request.getIndividualDetails().setForenames(" Daniel James ");
        request.getAddressDetails().addressLine2("  ");
        var normalised = normalizer.normalise(request);
        assertThat(normalised).isNotSameAs(request);
        assertThat(normalised.getIndividualDetails().getTitle()).isNull();
        assertThat(normalised.getIndividualDetails().getForenames()).isEqualTo(" Daniel James ");
        assertThat(normalised.getAddressDetails().getAddressLine2().orElse(null)).isNull();
        assertThat(request.getIndividualDetails().getTitle()).isEqualTo("   ");
    }

}
