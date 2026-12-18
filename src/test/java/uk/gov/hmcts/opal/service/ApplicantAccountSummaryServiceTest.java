package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.dto.ApplicantAccountSummaryData;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.logging.ApplicantAccountSummaryPersonalDataLogging;
import uk.gov.hmcts.opal.mapper.ApplicantAccountSummaryMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountSummaryRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.time.Clock;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

@ExtendWith(MockitoExtension.class)
class ApplicantAccountSummaryServiceTest {
    @Mock private ApplicantAccountSummaryRepository repository;
    @Mock private ApplicantAccountAccess access;
    @Mock private ApplicantAccountSummaryPersonalDataLogging logging;
    private ApplicantAccountSummaryService service;

    @BeforeEach
    void setup() throws IOException {
        service = new ApplicantAccountSummaryService(repository, access,
            Mappers.getMapper(ApplicantAccountSummaryMapper.class), logging, JsonMapper.builder().build(),
            new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
                .getResources("classpath*:openapi-bundled.yaml")), Clock.systemUTC());
    }

    @Test
    void deniedPermissionPreventsDatabaseReadAndLogging() {
        doThrow(new AccessDeniedException("Denied")).when(access).requireAccountView();
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(3L))
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(repository, logging);
    }

    @Test
    void noAssociationProducesSafeNotFoundWithoutLogging() {
        when(repository.findByAccountId(3L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(3L))
            .isInstanceOf(ApplicantAccountNotFoundException.class);
        verifyNoInteractions(logging);
    }

    @Test
    void multipleAssociationsNeverChooseFirst() {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data(), data()));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(3L)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(logging);
    }

    @Test
    void invalidVersionAndBrokenProjectionNeverLogOrInventVersion() {
        for (ApplicantAccountSummaryData row : List.of(data().toBuilder().versionNumber(null).build(),
            data().toBuilder().versionNumber(-1L).build(), data().toBuilder().respondentPartyId(null).build(),
            data().toBuilder().applicantAccountId(null).build(), data().toBuilder().isCreditor(null).build())) {
            when(repository.findByAccountId(3L)).thenReturn(List.of(row));
            assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(3L))
                .isInstanceOf(IllegalStateException.class);
        }
        verifyNoInteractions(logging);
    }

    @Test
    void validatedResponseUsesCreditorVersionAndPublishesSummaryEvent() {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data()));
        var result = service.getApplicantAccountAtAGlance(3L);
        assertThat(result.version()).isEqualTo(7L);
        assertThat(result.response().getRespondentAccountId()).isEqualTo("101");
        verify(logging).publish(eq(data()), any());
    }

    @Test
    void invalidResponseCannotPublishSuccessfulProcessing() {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data().toBuilder().surname(null).build()));
        assertThatThrownBy(() -> service.getApplicantAccountAtAGlance(3L)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(logging);
    }

    private static ApplicantAccountSummaryData data() {
        return ApplicantAccountSummaryData.builder().applicantAccountId(3L).applicantAccountPartyId(2L)
            .partyId(4L).accountNumber("SYNTH-A").versionNumber(7L).payByBacs(true).isCreditor(true)
            .forenames("Synthetic").surname("Applicant").restrictPersonalInformation(false)
            .addressLine1("Synthetic address").countryId(1L).respondentAccountId(101L)
            .respondentAccountNumber("SYNTH-R").respondentPartyId(5L).respondentForenames("Synthetic")
            .respondentSurname("Respondent").respondentRestrictPersonalInformation(false).build();
    }
}
