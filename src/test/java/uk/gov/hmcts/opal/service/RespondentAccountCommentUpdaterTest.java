package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mapstruct.factory.Mappers;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.BeanUtils;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.util.ReflectionTestUtils;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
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
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;

@ExtendWith(MockitoExtension.class)
class RespondentAccountCommentUpdaterTest {
    private static final MaintenanceUser USER = new MaintenanceUser(123L, "BUU-1", "Test caseworker", "192.0.2.1");
    private static final Instant NOW = Instant.parse("2026-12-03T12:00:00Z");
    @Mock
    private RespondentAccountWriteRepository accounts;
    @Mock
    private RespondentAccountCaseInformationRepository information;
    @Mock
    private MaintenanceUserService users;
    @Mock
    private RespondentAccountAuditRepository audit;
    @Mock
    private RespondentAccountResponseValidator responses;
    @Mock
    private RespondentAccountAlterationLogger logging;
    @Mock
    private EntityManager entityManager;
    private RespondentAccountCommentUpdater updater;

    @BeforeEach
    void prepare() {
        updater = new RespondentAccountCommentUpdater(information, accounts, users, new IfMatchValidator(), audit,
            Mappers.getMapper(RespondentAccountCaseInformationMapper.class), responses, logging, entityManager,
            Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void deniesAccessBeforeDisclosingAmbiguousRelationships() {
        when(information.findAccountComment(930001L))
            .thenReturn(List.of(snapshot(7L, "Existing comment"), snapshot(7L, "Existing comment")));
        when(users.requireAuthorisedUser((short) 31003, ACCOUNT_MAINTENANCE))
            .thenThrow(new AccessDeniedException("Not permitted"));
        assertThatThrownBy(() -> updater.update(930001L, "\"7\"", comment("Updated comment")))
            .isInstanceOf(AccessDeniedException.class);
        verify(information, never()).findById(any());
        verifyNoInteractions(accounts, audit, logging, entityManager);
    }

    @Test
    void rejectsAnAlreadyStaleRequestBeforeLoadingAWritableEntity() {
        authorize();
        when(information.findAccountComment(930001L)).thenReturn(List.of(snapshot(7L, "Existing comment")));
        assertThatThrownBy(() -> updater.update(930001L, "\"6\"", comment("Updated comment")))
            .isInstanceOf(ResourceConflictException.class);
        verify(information, never()).findById(any());
        verifyNoInteractions(accounts, audit, logging, entityManager);
    }

    @Test
    void rejectsStaleVersionEvenWhenTheSubmittedCommentIsUnchanged() {
        authorize();
        when(information.findAccountComment(930001L)).thenReturn(List.of(snapshot(8L, "Existing comment")));
        assertThatThrownBy(() -> updater.update(930001L, "\"7\"", comment("Existing comment")))
            .isInstanceOf(ResourceConflictException.class);
        verify(information, never()).findById(any());
        verifyNoInteractions(accounts, audit, logging, entityManager);
    }

    @Test
    void nullAndEmptyCommentAreEquivalentWithoutAnyAuditOrVersionWrite() {
        authorize();
        when(information.findAccountComment(930001L)).thenReturn(List.of(snapshot(7L, null)));
        var result = updater.update(930001L, "\"7\"", comment(""));
        assertThat(result.version()).isEqualTo(7);
        assertThat(result.response().getAccountComment()).isEmpty();
        verify(information, never()).findById(any());
        verifyNoInteractions(accounts, audit, logging, entityManager);
    }

    @Test
    void changedSaveFlushesAndAuditsBeforeVersionAndLogging() {
        authorize();
        var writable = BeanUtils.instantiateClass(RespondentAccountEntity.class);
        ReflectionTestUtils.setField(writable, "versionNumber", 7L);
        when(information.findById(930001L)).thenReturn(Optional.of(writable));
        when(information.findAccountComment(930001L))
            .thenReturn(List.of(snapshot(7L, "Existing comment"))).thenReturn(List.of(snapshot(8L, null)));
        when(accounts.advanceVersionIfCurrent(930001L, 7)).thenReturn(8L);
        var result = updater.update(930001L, "\"7\"", comment(""));
        assertThat(writable.getAccountComment()).isNull();
        assertThat(result.version()).isEqualTo(8);
        var order = inOrder(audit, entityManager, accounts, logging);
        order.verify(audit).initialise(930001L);
        order.verify(entityManager).flush();
        order.verify(audit).finalise(930001L, (short) 31003, "BUU-1");
        order.verify(accounts).advanceVersionIfCurrent(930001L, 7);
        order.verify(logging).logCaseInformation(930011L, USER, NOW);
        verify(responses).validate(eq(result.response()));
    }

    @Test
    void unchangedMaximumVersionRemainsReadableButCannotBeAdvanced() {
        authorize();
        when(information.findAccountComment(930001L))
            .thenReturn(List.of(snapshot(Long.MAX_VALUE, "Existing comment")));
        assertThat(updater.update(930001L, "\"" + Long.MAX_VALUE + "\"", comment("Existing comment")).version())
            .isEqualTo(Long.MAX_VALUE);
        assertThatThrownBy(() -> updater.update(930001L, "\"" + Long.MAX_VALUE + "\"", comment("Updated comment")))
            .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(audit, logging, entityManager);
    }

    private void authorize() {
        when(users.requireAuthorisedUser((short) 31003, ACCOUNT_MAINTENANCE)).thenReturn(USER);
    }

    private static RespondentAccountUpdateRequest comment(String text) {
        return new RespondentAccountUpdateRequest().accountComment(text);
    }

    private static RespondentAccountCaseInformationProjection snapshot(long version, String comment) {
        var fields = new HashMap<String, Object>();
        fields.put("accountComment", comment);
        return editorSnapshot(version, fields);
    }

    private static RespondentAccountCaseInformationProjection editorSnapshot(long version, Map<String, Object> values) {
        var fields = new HashMap<String, Object>(Map.of("respondentAccountId", 930001L, "businessUnitId", (short) 31003,
            "versionNumber", version, "respondentPartyId", 930011L));
        fields.putAll(values);
        return new SpelAwareProxyProjectionFactory().createProjection(RespondentAccountCaseInformationProjection.class,
            fields);
    }

}
