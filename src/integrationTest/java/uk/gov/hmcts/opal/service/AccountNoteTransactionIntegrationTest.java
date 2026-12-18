package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.generated.model.NoteAddRequest;
import uk.gov.hmcts.opal.generated.model.NoteInput;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.NoteRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.support.AccountNoteDatabaseFixture;
import uk.gov.hmcts.opal.validator.AccountNoteResponseValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.RM_ADD_ACCOUNT_NOTES;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccountNoteTransactionIntegrationTest extends BaseIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-15T10:30:00.123456789Z");
    @Autowired
    private AccountNoteService service;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoBean
    private MaintenanceUserService users;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;
    @MockitoSpyBean
    private NoteRepository notes;
    @MockitoSpyBean
    private RespondentAccountWriteRepository respondents;
    @MockitoSpyBean
    private AccountNoteResponseValidator responses;
    private AccountNoteDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new AccountNoteDatabaseFixture(jdbc, transactions);
        fixture.prepare();
        when(users.requireAuthorisedUser(AccountNoteDatabaseFixture.OWNING_BU, RM_ADD_ACCOUNT_NOTES))
            .thenReturn(new MaintenanceUser(123L, "BUU-1", "David Morgan", "192.0.2.1"));
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @ParameterizedTest
    @EnumSource(NoteAccountType.class)
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void commitsOneNoteAndOneReceivingRootVersionBeforeCollection(NoteAccountType type) {
        long id = switch (type) {
            case RESPONDENT_ACCOUNT -> 958001;
            case APPLICANT_ACCOUNT -> 958101;
            case MINOR_CREDITOR_ACCOUNT -> 958102;
        };
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var result = service.addNote(AccountNoteDatabaseFixture.OWNING_BU, "\"7\"", request(type, id));
            assertThat(result.getNoteId()).matches("[1-9][0-9]*");
            assertThat(result.getPostedBy()).isEqualTo("BUU-1");
            assertThat(result.getPostedByName()).isEqualTo("David Morgan");
            assertThat(result.getPostedDate().toInstant()).isEqualTo(Instant.parse("2026-12-15T10:30:00.123456Z"));
            verify(logging, never()).personalDataAccessLogAsync(any());
        });

        String table = type == NoteAccountType.RESPONDENT_ACCOUNT ? "respondent_accounts" : "creditor_accounts";
        String key = type == NoteAccountType.RESPONDENT_ACCOUNT ? "respondent_account_id" : "creditor_account_id";
        assertThat(jdbc.queryForObject("SELECT version_number FROM " + table + " WHERE " + key + "=?", Long.class, id))
            .isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT note_text FROM notes WHERE note_type='NT' AND associated_record_id=?",
            String.class, Long.toString(id))).isEqualTo("  Please telephone.\n");
        assertThat(jdbc.queryForObject("SELECT posted_date FROM notes WHERE note_type='NT' AND associated_record_id=?",
            LocalDateTime.class, Long.toString(id))).isEqualTo(LocalDateTime.parse("2026-12-15T10:30:00.123456"));
        verify(logging).personalDataAccessLogAsync(any());
        assertThat(jdbc.queryForObject("SELECT version_number FROM creditor_accounts WHERE creditor_account_id=958103",
            Long.class)).isEqualTo(7);
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void insertFailureRollsBackFlushedNoteWithoutAdvancingVersionOrPublishing() {
        var delegate = mockingDetails(notes).getMockCreationSettings().getDefaultAnswer();
        doAnswer(call -> {
            delegate.answer(call);
            assertThat(noteCount()).isEqualTo(1);
            throw new DataIntegrityViolationException("PRIVATE_NOTE_INSERT_FAILURE");
        }).when(notes).saveAndFlush(any());

        assertThatThrownBy(this::addRespondentNote).isInstanceOf(DataIntegrityViolationException.class);
        assertUnchanged();
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void conditionalVersionFailureRollsBackTheInsertedNote() {
        doThrow(new ObjectOptimisticLockingFailureException(RespondentAccountEntity.class, 958001L))
            .when(respondents).advanceVersionIfCurrent(958001L, 7L);

        assertThatThrownBy(this::addRespondentNote).isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertUnchanged();
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void invalidSavedResponseRollsBackTheAlreadyAdvancedVersionAndNote() {
        doThrow(new IllegalStateException("Invalid saved account note")).when(responses).validate(any());

        assertThatThrownBy(this::addRespondentNote).isInstanceOf(IllegalStateException.class);
        assertUnchanged();
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void anOuterRollbackCannotEmitSuccessfulCollection() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            addRespondentNote();
            status.setRollbackOnly();
        });
        assertUnchanged();
    }

    private void addRespondentNote() {
        service.addNote(AccountNoteDatabaseFixture.OWNING_BU, "\"7\"",
            request(NoteAccountType.RESPONDENT_ACCOUNT, 958001));
    }

    private void assertUnchanged() {
        assertThat(noteCount()).isZero();
        assertThat(jdbc.queryForObject("SELECT version_number FROM respondent_accounts "
            + "WHERE respondent_account_id=958001",
            Long.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT note_text FROM notes "
            + "WHERE note_type='MN' AND associated_record_id='958001'",
            String.class)).isEqualTo("Imported maintenance note.");
        verify(logging, never()).personalDataAccessLogAsync(any());
    }

    private long noteCount() {
        return jdbc.queryForObject("SELECT count(*) FROM notes WHERE note_type='NT' AND associated_record_id='958001'",
            Long.class);
    }

    private static NoteAddRequest request(NoteAccountType type, long id) {
        return new NoteAddRequest().note(new NoteInput().recordType(type).recordId(Long.toString(id))
            .noteType(NoteInput.NoteTypeEnum.NT).noteText("  Please telephone.\n"));
    }
}
