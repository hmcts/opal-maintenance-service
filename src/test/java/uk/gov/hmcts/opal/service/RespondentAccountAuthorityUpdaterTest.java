package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.springframework.beans.BeanUtils;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.entity.MajorCreditorEntity;
import uk.gov.hmcts.opal.entity.RespondentAccountAssociationEntity;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateAuthority;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateRequest;
import uk.gov.hmcts.opal.logging.RespondentAccountAlterationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountCaseInformationMapper;
import uk.gov.hmcts.opal.repository.MajorCreditorRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountAssociationRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationProjection;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;

import java.time.Clock;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RespondentAccountAuthorityUpdaterTest {
    private final RespondentAccountCaseInformationRepository repository =
        mock(RespondentAccountCaseInformationRepository.class);
    private final RespondentAccountWriteRepository accounts = mock(RespondentAccountWriteRepository.class);
    private final MaintenanceUserService users = mock(MaintenanceUserService.class);
    private final RespondentAccountAuditRepository audit = mock(RespondentAccountAuditRepository.class);
    private final RespondentAccountAssociationRepository associations =
        mock(RespondentAccountAssociationRepository.class);
    private final MajorCreditorRepository majorCreditors = mock(MajorCreditorRepository.class);
    private final RespondentAccountAlterationLogger logging = mock(RespondentAccountAlterationLogger.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final RespondentAccountAuthorityUpdater updater = new RespondentAccountAuthorityUpdater(
        repository, accounts, users, new IfMatchValidator(), audit,
        Mappers.getMapper(RespondentAccountCaseInformationMapper.class), mock(RespondentAccountResponseValidator.class),
        logging, entityManager, Clock.systemUTC(), associations, majorCreditors);

    @Test
    void absentSelectionAndLegacyEmptyReferencesAreAnUnchangedCompleteGroup() {
        load(snapshot(7, null, null, "", ""));
        var result = updater.update(930001L, "\"7\"", request(null, null, null));
        assertThat(result.version()).isEqualTo(7);
        verifyNoInteractions(majorCreditors, associations, accounts, audit, logging, entityManager);
    }

    @Test
    void equivalentNumericIdsResolveOnceWithoutWritingOrAdvancingVersion() {
        load(snapshot(7, 931201L, "Paris Central Authority", "FR/2026/00482", "CA/2026/01842"));
        when(majorCreditors.findById(931201L)).thenReturn(Optional.of(eligible(931201L)));
        var result = updater.update(930001L, "\"7\"",
            request("000931201", "FR/2026/00482", "CA/2026/01842"));
        assertThat(result.version()).isEqualTo(7);
        verify(majorCreditors).findById(931201L);
        verifyNoInteractions(associations, accounts, audit, logging, entityManager);
    }

    @Test
    void missingPreviousAuthorityNamePreventsRemovingItsAuditBeforeImage() {
        load(snapshot(7, 931201L, null, null, null));
        assertThatThrownBy(() -> updater.update(930001L, "\"7\"", request(null, null, null)))
            .isInstanceOf(IllegalStateException.class)
            .hasMessage("Respondent Central Authority relationship is invalid");
        verifyNoInteractions(majorCreditors, associations, accounts, audit, logging, entityManager);
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactive", "not-authority", "other-bu"})
    void selectedAuthorityMustBeActiveCentralAndInTheOwningBusinessUnit(String scenario) {
        load(snapshot(7, null, null, null, null));
        when(majorCreditors.findById(931202L)).thenReturn(Optional.of(MajorCreditorEntity.builder()
            .majorCreditorId(931202L).active(!scenario.equals("inactive"))
            .centralAuthority(!scenario.equals("not-authority"))
            .businessUnitId((short) (scenario.equals("other-bu") ? 31004 : 31003)).build()));
        assertThatThrownBy(() -> updater.update(930001L, "\"7\"", request("931202", null, null)))
            .isInstanceOf(OpalApiException.class);
        verifyNoInteractions(associations, accounts, audit, logging, entityManager);
    }

    @Test
    void replacementKeepsAssociationIdentityAndFlushesItBeforeChangingRootReferences() {
        load(snapshot(7, 931201L, "Paris Central Authority", "FR/2026/00482", "CA/2026/01842"));
        when(repository.findAuthority(930001L))
            .thenReturn(List.of(snapshot(7, 931201L, "Paris Central Authority", "FR/2026/00482", "CA/2026/01842")))
            .thenReturn(List.of(snapshot(8, 931202L, "London Central Authority", null, "CA/2026/01843")));
        when(majorCreditors.findById(931202L)).thenReturn(Optional.of(eligible(931202L)));
        var association = RespondentAccountAssociationEntity.builder().respondentAccountPartyId(931101L)
            .respondentAccountId(930001L).associatedAccountId(931201L).associationType("Central Authority").build();
        when(associations.findCentralAuthorities(930001L)).thenReturn(List.of(association));
        var target = BeanUtils.instantiateClass(RespondentAccountEntity.class);
        target.setRemoReference("FR/2026/00482");
        target.setCaReference("CA/2026/01842");
        when(repository.findById(930001L)).thenReturn(Optional.of(target));
        when(accounts.advanceVersionIfCurrent(930001L, 7)).thenReturn(8L);
        var flushes = new AtomicInteger();
        doAnswer(invocation -> {
            assertThat(association.getAssociatedAccountId()).isEqualTo(931202L);
            if (flushes.getAndIncrement() == 0) {
                assertThat(target.getRemoReference()).isEqualTo("FR/2026/00482");
                assertThat(target.getCaReference()).isEqualTo("CA/2026/01842");
            }
            return null;
        }).when(entityManager).flush();

        var result = updater.update(930001L, "\"7\"", request("931202", null, "CA/2026/01843"));

        assertThat(result.version()).isEqualTo(8);
        assertThat(association.getRespondentAccountPartyId()).isEqualTo(931101L);
        assertThat(target.getRemoReference()).isNull();
        assertThat(target.getCaReference()).isEqualTo("CA/2026/01843");
        assertThat(flushes).hasValue(2);
        verify(majorCreditors).findById(931202L);
        verify(associations, never()).delete(association);
    }

    private void load(RespondentAccountCaseInformationProjection before) {
        when(repository.findAuthority(930001L)).thenReturn(List.of(before));
        when(users.requireAuthorisedUser(any(), any()))
            .thenReturn(new MaintenanceUser(123L, "BUU-1", "Test caseworker", "192.0.2.1"));
    }

    private static MajorCreditorEntity eligible(Long id) {
        return MajorCreditorEntity.builder().majorCreditorId(id).active(true).centralAuthority(true)
            .businessUnitId((short) 31003).build();
    }

    private static RespondentAccountUpdateRequest request(String id, String remo, String ca) {
        return new RespondentAccountUpdateRequest().authority(new RespondentAccountUpdateAuthority()
            .centralAuthorityId(id).remoReference(remo).caReference(ca));
    }

    private static RespondentAccountCaseInformationProjection snapshot(long version, Long id, String name,
                                                                      String remo, String ca) {
        var fields = new HashMap<String, Object>(Map.of("respondentAccountId", 930001L,
            "businessUnitId", (short) 31003, "versionNumber", version, "respondentPartyId", 930011L));
        fields.put("authorityAssociationId", id == null ? null : 931101L);
        fields.put("centralAuthorityId", id);
        fields.put("centralAuthorityName", name);
        fields.put("remoReference", remo);
        fields.put("caReference", ca);
        return new SpelAwareProxyProjectionFactory().createProjection(RespondentAccountCaseInformationProjection.class,
            fields);
    }
}
