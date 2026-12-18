package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderAccountStatusReference;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderPartyDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderSummaryResponse;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

class ApplicantAccountHeaderSerializationTest {
    @Test
    void generatedNonCreditorModelOmitsNullAndWithheldProperties() throws IOException {
        var model = new ApplicantAccountHeaderSummaryResponse().applicantAccountId("3").respondentAccountId("101")
            .applicantAccountPartyId("2").partyId("4").applicantAccountNumber("SYNTH-A").businessUnitId(1)
            .version(7L).isCreditor(false).hasOutstandingCaseHearing(false)
            .partyDetails(new ApplicantAccountHeaderPartyDetails().organisation(false)
                .individualDetails(new ApplicantAccountHeaderIndividualDetails()
                    .forenames("Synthetic").surname("Applicant")))
            .accountStatusReference(new ApplicantAccountHeaderAccountStatusReference()
                .accountStatusCode(ApplicantAccountHeaderAccountStatusReference.AccountStatusCodeEnum.L)
                .accountStatusDisplayName(
                    ApplicantAccountHeaderAccountStatusReference.AccountStatusDisplayNameEnum.LIVE));
        var json = JsonMapper.builder().build();
        byte[] bytes = json.writeValueAsBytes(model);
        var tree = json.readTree(bytes);
        assertThat(tree.has("awaiting_payout")).isFalse();
        assertThat(tree.has("payment_hold")).isFalse();
        assertThat(tree.at("/party_details/organisation_details").isMissingNode()).isTrue();
        assertThat(tree.at("/party_details/individual_details/title").isMissingNode()).isTrue();
        var validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
        assertThatCode(() -> validator.validate("ApplicantAccountHeaderSummaryResponse", bytes))
            .doesNotThrowAnyException();
    }
}
