package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.entity.PartyEntity;
import uk.gov.hmcts.opal.entity.DebtorDetailEntity;
import uk.gov.hmcts.opal.entity.ThirdPartyContactEntity;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.mapper.RespondentAccountPartyMapperImpl;
import uk.gov.hmcts.opal.logging.RespondentAccountPartyAlterationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountPartyReplacementMapperImpl;
import uk.gov.hmcts.opal.repository.AliasRepository;
import uk.gov.hmcts.opal.repository.DebtorDetailRepository;
import uk.gov.hmcts.opal.repository.PartyRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountAssociationProjection;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.repository.ThirdPartyContactRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.validator.RespondentAccountPartyReplacementValidator;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.stored;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.typedRequest;

class RespondentAccountPartyReplacementServiceTest {
    private final RespondentAccountWriteRepository accounts = mock(RespondentAccountWriteRepository.class);
    private final PartyRepository parties = mock(PartyRepository.class);
    private final AliasRepository aliases = mock(AliasRepository.class);
    private final DebtorDetailRepository debtors = mock(DebtorDetailRepository.class);
    private final ThirdPartyContactRepository contacts = mock(ThirdPartyContactRepository.class);
    private final RespondentAccountPartyRepository reads = mock(RespondentAccountPartyRepository.class);
    private final RespondentAccountAuditRepository audit = mock(RespondentAccountAuditRepository.class);
    private final MaintenanceUserService users = mock(MaintenanceUserService.class);
    private final RespondentAccountResponseValidator responses = mock(RespondentAccountResponseValidator.class);
    private final EntityManager entityManager = mock(EntityManager.class);
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final RespondentAccountEntity root = mock(RespondentAccountEntity.class);
    private final RespondentAccountAssociationProjection association =
        mock(RespondentAccountAssociationProjection.class);
    private final RespondentAccountPartyReplacementService service = new RespondentAccountPartyReplacementService(
        accounts, new RespondentAccountPartyLockService(accounts, parties, aliases, debtors, contacts),
        aliases, debtors, contacts, reads, audit, new RespondentAccountPartyMapperImpl(),
        new RespondentAccountPartyReplacementMapperImpl(), new RespondentAccountPartyRequestNormalizer(),
        mock(RespondentAccountPartyReplacementValidator.class),
        new RespondentAccountPartyChangeDetector(), users, new IfMatchValidator(), responses, entityManager,
        new RespondentAccountPartyAlterationLogger(events),
        Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC));

    @BeforeEach
    void prepare() {
        when(accounts.findLockedById(930001L)).thenReturn(Optional.of(root));
        when(root.getRespondentAccountId()).thenReturn(930001L);
        when(root.getBusinessUnitId()).thenReturn((short) 31003);
        when(root.getVersionNumber()).thenReturn(7L);
        when(root.getDebtorDetailId()).thenReturn(930301L);
        when(root.getThirdPartyContactId()).thenReturn(930401L);
        when(debtors.findLockedByDebtorDetailId(930301L)).thenReturn(Optional.of(new DebtorDetailEntity()));
        when(contacts.findLockedByThirdPartyContactId(930401L)).thenReturn(Optional.of(new ThirdPartyContactEntity()));
        when(association.getRespondentAccountPartyId()).thenReturn(930101L);
        when(association.getPartyId()).thenReturn(930011L);
        when(accounts.findRespondentAssociations(930001L)).thenReturn(List.of(association));
        when(users.requireAuthorisedUser(any(), any())).thenReturn(
            new MaintenanceUser(123L, "test-bu-user", "Test user", "192.0.2.1"));
        when(parties.findLockedByPartyId(930011L)).thenReturn(Optional.of(new PartyEntity()));
        when(reads.findParty(930001L)).thenReturn(stored().rows());
    }

    @Test
    void noOpReturnsCurrentVersionWithoutAuditWritesOrEvents() {
        var response = service.replaceParty(930001L, "\"7\"", typedRequest());
        assertThat(response.version()).isEqualTo(7);
        assertThat(response.response().getRespondentAccountParty().getPartyId()).isEqualTo("930011");
        verifyNoInteractions(audit, events);
        verify(entityManager, org.mockito.Mockito.never()).flush();
    }

    @Test
    void staleNoOpStillConflictsBeforeAuditOrPersonalDataReads() {
        assertThatThrownBy(() -> service.replaceParty(930001L, "\"6\"", typedRequest()))
            .isInstanceOf(ResourceConflictException.class);
        verifyNoInteractions(audit, reads, events);
    }

    @Test
    void missingAccountIsNotFound() {
        when(accounts.findLockedById(930001L)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.replaceParty(930001L, "\"7\"", typedRequest()))
            .isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(users, reads, audit, events);
    }

    @Test
    void missingRespondentAssociationIsNotFound() {
        when(accounts.findRespondentAssociations(930001L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.replaceParty(930001L, "\"7\"", typedRequest()))
            .isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(audit, reads, events);
    }

    @Test
    void duplicateRespondentsAreAnAmbiguousStoredResource() {
        when(accounts.findRespondentAssociations(930001L)).thenReturn(List.of(association, association));
        assertThatThrownBy(() -> service.replaceParty(930001L, "\"7\"", typedRequest()))
            .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(audit, reads, events);
    }

    @Test
    void changedSharedPartyConflictsBeforeAudit() {
        when(accounts.hasOtherPartyReferences(930001L, 930011L)).thenReturn(true);
        var request = typedRequest();
        request.getRespondentAccountParty().getIndividualDetails().setSurname("Wilson");
        assertThatThrownBy(() -> service.replaceParty(930001L, "\"7\"", request))
            .isInstanceOf(ResourceConflictException.class);
        verifyNoInteractions(audit, events);
    }
}
