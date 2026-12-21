package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mapstruct.factory.Mappers;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.security.access.AccessDeniedException;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.entity.NoteEntity;
import uk.gov.hmcts.opal.event.AccountNoteCreatedEvent;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.generated.model.NoteAddRequest;
import uk.gov.hmcts.opal.generated.model.NoteInput;
import uk.gov.hmcts.opal.mapper.AccountNoteMapper;
import uk.gov.hmcts.opal.repository.AccountNoteTargetProjection;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.repository.NoteRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.validator.AccountNoteResponseValidator;
import uk.gov.hmcts.opal.validator.IfMatchValidator;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.RM_ADD_ACCOUNT_NOTES;

class AccountNoteServiceTest {

    private static final short BU = 31981;
    private static final Instant NOW = Instant.parse("2026-12-15T10:30:00.123456789Z");
    private static final MaintenanceUser AUTHOR = new MaintenanceUser(123L, "BUU-1", "David Morgan", "192.0.2.1");
    private static AccountNoteResponseValidator responses;
    private final RespondentAccountWriteRepository respondents = mock(RespondentAccountWriteRepository.class);
    private final CreditorAccountRepository creditors = mock(CreditorAccountRepository.class);
    private final NoteRepository notes = mock(NoteRepository.class);
    private final MaintenanceUserService users = mock(MaintenanceUserService.class);
    private final List<Object> events = new ArrayList<>();
    private AccountNoteService service;

    @BeforeAll
    static void loadSchema() throws IOException {
        responses = new AccountNoteResponseValidator(new OpenApiSchemaValidator(
            new PathMatchingResourcePatternResolver().getResources("classpath*:openapi-bundled.yaml")),
            JsonMapper.builder().build());
    }

    @AfterAll
    static void releaseSchema() {
        responses = null;
    }

    @BeforeEach
    void prepare() {
        service = new AccountNoteService(respondents, creditors, notes, users, new IfMatchValidator(),
            Mappers.getMapper(AccountNoteMapper.class), responses, events::add, Clock.fixed(NOW, ZoneOffset.UTC));
        when(users.requireAuthorisedUser(BU, RM_ADD_ACCOUNT_NOTES)).thenReturn(AUTHOR);
        when(notes.saveAndFlush(any(NoteEntity.class))).thenAnswer(call -> {
            NoteEntity note = call.getArgument(0);
            note.setNoteId(45L);
            return note;
        });
    }

    @ParameterizedTest
    @EnumSource(NoteAccountType.class)
    void savesAgainstTheCorrectRootWithAuthenticatedAuthorAndUtcTime(NoteAccountType type) {
        long id = accountId(type);
        target(type, id, 7L);

        var response = service.addNote(BU, "\"7\"", request(type, Long.toString(id)));

        assertThat(response.getNoteId()).isEqualTo("45");
        assertThat(response.getRecordId()).isEqualTo(Long.toString(id));
        assertThat(response.getRecordType()).isEqualTo(type);
        assertThat(response.getNoteText()).isEqualTo("  Please telephone.\n");
        assertThat(response.getPostedBy()).isEqualTo("BUU-1");
        assertThat(response.getPostedByName()).isEqualTo("David Morgan");
        assertThat(response.getPostedDate().toInstant()).isEqualTo(Instant.parse("2026-12-15T10:30:00.123456Z"));
        verify(notes).saveAndFlush(any(NoteEntity.class));
        if (type == NoteAccountType.RESPONDENT_ACCOUNT) {
            verify(respondents).advanceVersionIfCurrent(id, 7);
            verify(creditors, never()).advanceVersionIfCurrent(anyLong(), anyLong());
        } else {
            verify(creditors).advanceVersionIfCurrent(id, 7);
            verify(respondents, never()).advanceVersionIfCurrent(anyLong(), anyLong());
        }
        assertThat(events).singleElement().isInstanceOfSatisfying(AccountNoteCreatedEvent.class, event -> {
            assertThat(event.accountId()).isEqualTo(id);
            assertThat(event.associatedRecordType()).isEqualTo(type == NoteAccountType.RESPONDENT_ACCOUNT
                ? "respondent_accounts" : "creditor_accounts");
            assertThat(event.userId()).isEqualTo(123);
            assertThat(event.ipAddress()).isEqualTo("192.0.2.1");
            assertThat(event.occurredAt()).isEqualTo(Instant.parse("2026-12-15T10:30:00.123456Z"));
        });
    }

    @Test
    void rejectsStaleVersionsWithoutSavingOrPublishing() {
        target(NoteAccountType.RESPONDENT_ACCOUNT, 958001, 7L);
        assertThatThrownBy(() -> service.addNote(BU, "\"6\"", request(NoteAccountType.RESPONDENT_ACCOUNT, "958001")))
            .isInstanceOf(ResourceConflictException.class);
        verifyNoInteractions(notes);
        assertThat(events).isEmpty();
    }

    @Test
    void rejectsWrongBusinessUnitBeforeSaving() {
        target(NoteAccountType.RESPONDENT_ACCOUNT, 958001, 7L);
        assertThatThrownBy(() -> service.addNote((short) 31982, "\"7\"",
            request(NoteAccountType.RESPONDENT_ACCOUNT, "958001"))).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(notes);
        assertThat(events).isEmpty();
    }

    @Test
    void requiresNotesPermissionInTheStoredOwningBusinessUnit() {
        target(NoteAccountType.RESPONDENT_ACCOUNT, 958001, 7L);
        when(users.requireAuthorisedUser(BU, RM_ADD_ACCOUNT_NOTES)).thenThrow(new AccessDeniedException("Denied"));
        assertThatThrownBy(() -> service.addNote(BU, "\"7\"", request(NoteAccountType.RESPONDENT_ACCOUNT, "958001")))
            .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(notes);
        assertThat(events).isEmpty();
    }

    @Test
    void missingAccountDoesNotSaveOrPublish() {
        assertThatThrownBy(() -> service.addNote(BU, "\"7\"", request(NoteAccountType.RESPONDENT_ACCOUNT, "958001")))
            .isInstanceOf(EntityNotFoundException.class);
        verifyNoInteractions(notes, users);
        assertThat(events).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"0", "-1", "001", "9223372036854775808", "PRIVATE_IDENTIFIER"})
    void rejectsInvalidIdentifiersWithoutReadingAccountsOrExposingThem(String id) {
        assertThatThrownBy(() -> service.addNote(BU, "\"7\"", request(NoteAccountType.RESPONDENT_ACCOUNT, id)))
            .isInstanceOf(OpalApiException.class).hasMessageNotContaining("PRIVATE_IDENTIFIER");
        verifyNoInteractions(respondents, creditors, users, notes);
        assertThat(events).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(longs = {-1, Long.MAX_VALUE})
    void invalidStoredVersionsCannotCreateANote(Long version) {
        target(NoteAccountType.RESPONDENT_ACCOUNT, 958001, version);
        String ifMatch = version != null && version == Long.MAX_VALUE ? "\"9223372036854775807\"" : "\"7\"";
        assertThatThrownBy(() -> service.addNote(BU, ifMatch, request(NoteAccountType.RESPONDENT_ACCOUNT, "958001")))
            .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(notes);
        assertThat(events).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"id", "name", "nul"})
    void invalidServerMetadataFailsBeforeInsertion(String field) {
        target(NoteAccountType.RESPONDENT_ACCOUNT, 958001, 7L);
        String userId = field.equals("id") ? "X".repeat(21) : "BUU-1";
        String name = field.equals("name") ? "N".repeat(101)
            : field.equals("nul") ? "David\u0000Morgan" : "David Morgan";
        when(users.requireAuthorisedUser(BU, RM_ADD_ACCOUNT_NOTES))
            .thenReturn(new MaintenanceUser(123L, userId, name, "192.0.2.1"));
        assertThatThrownBy(() -> service.addNote(BU, "\"7\"", request(NoteAccountType.RESPONDENT_ACCOUNT, "958001")))
            .isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(notes);
        assertThat(events).isEmpty();
    }

    private void target(NoteAccountType type, long id, Long version) {
        var snapshot = Optional.<AccountNoteTargetProjection>of(new Target(id, BU, version));
        switch (type) {
            case RESPONDENT_ACCOUNT -> when(respondents.findNoteTargetById(id)).thenReturn(snapshot);
            case APPLICANT_ACCOUNT -> when(creditors.findApplicantNoteTargetById(id)).thenReturn(snapshot);
            case MINOR_CREDITOR_ACCOUNT -> when(creditors.findMinorCreditorNoteTargetById(id)).thenReturn(snapshot);
        }
    }

    private static long accountId(NoteAccountType type) {
        return switch (type) {
            case RESPONDENT_ACCOUNT -> 958001;
            case APPLICANT_ACCOUNT -> 958101;
            case MINOR_CREDITOR_ACCOUNT -> 958102;
        };
    }

    private static NoteAddRequest request(NoteAccountType type, String id) {
        return new NoteAddRequest().note(new NoteInput().recordType(type).recordId(id)
            .noteType(NoteInput.NoteTypeEnum.NT).noteText("  Please telephone.\n"));
    }

    private record Target(Long accountId, Short businessUnitId, Long versionNumber)
        implements AccountNoteTargetProjection {
        @Override
        public Long getAccountId() {
            return accountId;
        }

        @Override
        public Short getBusinessUnitId() {
            return businessUnitId;
        }

        @Override
        public Long getVersionNumber() {
            return versionNumber;
        }
    }
}
