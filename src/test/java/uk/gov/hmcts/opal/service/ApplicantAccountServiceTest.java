package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.dto.ApplicantAccountData;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.logging.ApplicantAccountPersonalDataLogging;
import uk.gov.hmcts.opal.mapper.ApplicantAccountMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ApplicantAccountServiceTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    @Mock private ApplicantAccountRepository repository;
    @Mock private ApplicantAccountAccess access;
    @Mock private ApplicantAccountMapper mapper;
    @Mock private ApplicantAccountPersonalDataLogging logging;
    private ApplicantAccountService service;

    @BeforeEach
    void setUp() {
        service = new ApplicantAccountService(repository, access, mapper, logging);
    }

    @Test
    void deniedViewDoesNotReadAccount() {
        doThrow(new AccessDeniedException("Denied")).when(access).requireAccountView();
        assertThatThrownBy(() -> service.getApplicantAccount(10L)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(repository, mapper);
    }

    @Test
    void missingAssociationProducesSpecificNotFound() {
        when(repository.findByAccountId(10L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.getApplicantAccount(10L))
            .isInstanceOf(ApplicantAccountNotFoundException.class).hasMessage("Applicant account not found.");
        verifyNoInteractions(mapper);
    }

    @Test
    void ambiguousAssociationNeverSelectsArbitraryRow() {
        ApplicantAccountData row = row("7");
        when(repository.findByAccountId(10L)).thenReturn(List.of(row, row));
        assertThatThrownBy(() -> service.getApplicantAccount(10L)).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(mapper);
    }

    @Test
    void creditorVersionGovernsResponseAndStoredBusinessUnitGovernsBanking() {
        ApplicantAccountData row = row("7");
        when(repository.findByAccountId(10L)).thenReturn(List.of(row));
        when(access.canViewBanking((short) 2)).thenReturn(true);
        ApplicantAccountGetResponse response = new ApplicantAccountGetResponse();
        when(mapper.toResponse(row, true)).thenReturn(response);
        var result = service.getApplicantAccount(10L);
        assertThat(result.version()).isEqualTo(7L);
        assertThat(result.response()).isSameAs(response);
    }

    @Test
    void missingOrNegativeVersionCannotFabricateEtag() {
        for (String version : List.of("null", "-1")) {
            when(repository.findByAccountId(10L)).thenReturn(List.of(row(version)));
            assertThatThrownBy(() -> service.getApplicantAccount(10L)).isInstanceOf(IllegalStateException.class);
        }
        verifyNoInteractions(mapper);
    }

    private static ApplicantAccountData row(String version) {
        return new ApplicantAccountData(JSON.readTree("{\"business_unit_id\":2,\"version_number\":" + version + "}"),
            JSON.createObjectNode(), JSON.nullNode(), JSON.createArrayNode(), 1L, 2L);
    }
}
