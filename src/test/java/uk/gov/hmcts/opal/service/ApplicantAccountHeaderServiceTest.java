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
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.mapper.ApplicantAccountHeaderMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountHeaderRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApplicantAccountHeaderServiceTest {
    @Mock private ApplicantAccountHeaderRepository repository;
    @Mock private ApplicantAccountAccess access;
    private ApplicantAccountHeaderService service;

    @BeforeEach
    void setup() throws IOException {
        service = new ApplicantAccountHeaderService(repository, access,
            Mappers.getMapper(ApplicantAccountHeaderMapper.class), JsonMapper.builder().build(),
            new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
                .getResources("classpath*:openapi-bundled.yaml")));
    }

    @Test
    void deniedPermissionPreventsDatabaseRead() {
        doThrow(new AccessDeniedException("Denied")).when(access).requireAccountView();
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(3L))
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(repository);
    }

    @Test
    void noAssociationProducesSafeNotFound() {
        when(repository.findByAccountId(3L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(3L))
            .isInstanceOf(ApplicantAccountNotFoundException.class);
    }

    @Test
    void multipleAssociationsNeverChooseFirst() {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data(), data()));
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(3L))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void invalidVersionAndBrokenProjectionCannotReturnData() {
        for (ApplicantAccountHeaderData row : List.of(data().toBuilder().versionNumber(null).build(),
            data().toBuilder().versionNumber(-1L).build(), data().toBuilder().respondentAccountId(null).build(),
            data().toBuilder().applicantAccountId(8L).build(), data().toBuilder().isCreditor(null).build())) {
            when(repository.findByAccountId(3L)).thenReturn(List.of(row));
            assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(3L))
                .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void validatedResponseUsesCreditorVersion() {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data()));
        var result = service.getApplicantAccountHeaderSummary(3L);
        assertThat(result.version()).isEqualTo(7L);
        assertThat(result.response().getRespondentAccountId()).isEqualTo("101");
    }

    @Test
    void invalidResponseCannotBeReturned() {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data().toBuilder().surname(null).build()));
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(3L))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void missingCreditorAccountIsNotFound() {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data().toBuilder().applicantAccountId(null)
            .accountExists(false).build()));
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(3L))
            .isInstanceOf(ApplicantAccountNotFoundException.class);
    }

    @Test
    void absentViewProjectionForExistingAccountIsStillInvalid() {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data().toBuilder().applicantAccountId(null).build()));
        assertThatThrownBy(() -> service.getApplicantAccountHeaderSummary(3L))
            .isInstanceOf(IllegalStateException.class);
    }

    private static ApplicantAccountHeaderData data() {
        return ApplicantAccountHeaderData.builder().accountExists(true).applicantAccountId(3L).respondentAccountId(101L)
            .applicantAccountPartyId(2L).partyId(4L).accountNumber("SYNTH-A").businessUnitId((short) 1)
            .versionNumber(7L).accountStatus("L").organisation(false).forenames("Synthetic").surname("Applicant")
            .isCreditor(true).awaitingPayout(new java.math.BigDecimal("12.75")).paymentHold(true).build();
    }
}
