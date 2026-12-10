package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateRequest;
import uk.gov.hmcts.opal.logging.RespondentAccountAlterationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountCaseInformationMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationProjection;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RespondentAccountCaseTypeUpdaterTest {
    private final RespondentAccountCaseInformationRepository repository =
        mock(RespondentAccountCaseInformationRepository.class);
    private final RespondentAccountWriteRepository accounts = mock(RespondentAccountWriteRepository.class);
    private final MaintenanceUserService users = mock(MaintenanceUserService.class);
    private final RespondentAccountAuditRepository audit = mock(RespondentAccountAuditRepository.class);
    private final RespondentAccountAlterationLogger logging = mock(RespondentAccountAlterationLogger.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final RespondentAccountCaseTypeUpdater updater = new RespondentAccountCaseTypeUpdater(
        repository, accounts, users, new IfMatchValidator(), audit,
        Mappers.getMapper(RespondentAccountCaseInformationMapper.class), mock(RespondentAccountResponseValidator.class),
        logging, entityManager, Clock.systemUTC());

    @ParameterizedTest
    @ValueSource(strings = {"REMO In", "REMO Out", "REMO Out (CMS)"})
    void unchangedCaseTypeReturnsOnlyItsGroupWithoutAnyWrites(String caseType) {
        var before = new SpelAwareProxyProjectionFactory().createProjection(
            RespondentAccountCaseInformationProjection.class, Map.of("respondentAccountId", 930001L,
                "businessUnitId", (short) 31003, "versionNumber", 7L, "respondentPartyId", 930011L,
                "casefileType", caseType));
        when(repository.findCaseType(930001L)).thenReturn(List.of(before));
        when(users.requireAuthorisedUser(any(), any()))
            .thenReturn(new MaintenanceUser(123L, "BUU-1", "Test caseworker", "192.0.2.1"));
        var request = new RespondentAccountUpdateRequest()
            .caseType(RespondentAccountUpdateRequest.CaseTypeEnum.fromValue(caseType));

        var result = updater.update(930001L, "\"7\"", request);

        assertThat(result.version()).isEqualTo(7);
        assertThat(result.response().getCaseType().getValue()).isEqualTo(caseType);
        assertThat(result.response().getAccountComment()).isNull();
        assertThat(result.response().getAuthority()).isNull();
        verify(repository, never()).findAccountComment(any());
        verify(repository, never()).findAuthority(any());
        verifyNoInteractions(accounts, audit, logging, entityManager);
    }
}
