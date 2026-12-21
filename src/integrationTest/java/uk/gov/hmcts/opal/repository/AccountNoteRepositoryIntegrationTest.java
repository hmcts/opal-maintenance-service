package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.generated.model.NoteInput;
import uk.gov.hmcts.opal.mapper.AccountNoteMapper;
import uk.gov.hmcts.opal.support.AccountNoteDatabaseFixture;
import uk.gov.hmcts.opal.validator.AccountNoteResponseValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class AccountNoteRepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private RespondentAccountWriteRepository respondents;
    @Autowired
    private CreditorAccountRepository creditors;
    @Autowired
    private NoteRepository notes;
    @Autowired
    private AccountNoteMapper mapper;
    @Autowired
    private AccountNoteResponseValidator responses;
    private AccountNoteDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new AccountNoteDatabaseFixture(jdbc, transactions);
        fixture.prepare();
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void resolvesOnlyTheRequestedReceivingAccountRoleWithoutPartyData() {
        var respondent = respondents.findNoteTargetById(958001L).orElseThrow();
        assertThat(respondent.getAccountId()).isEqualTo(958001);
        assertThat(respondent.getBusinessUnitId()).isEqualTo(AccountNoteDatabaseFixture.OWNING_BU);
        assertThat(respondent.getVersionNumber()).isEqualTo(7);
        assertThat(creditors.findApplicantNoteTargetById(958101L)).isPresent();
        assertThat(creditors.findMinorCreditorNoteTargetById(958102L)).isPresent();
        assertThat(creditors.findApplicantNoteTargetById(958102L)).isEmpty();
        assertThat(creditors.findMinorCreditorNoteTargetById(958104L)).isEmpty();
        assertThat(respondents.findNoteTargetById(958101L)).isEmpty();
        assertThat(creditors.findApplicantNoteTargetById(999999L)).isEmpty();
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void applicantLinksDoNotMultiplyTheSharedCreditorTarget() {
        var applicant = creditors.findApplicantNoteTargetById(958103L).orElseThrow();
        var minor = creditors.findMinorCreditorNoteTargetById(958103L).orElseThrow();
        assertThat(applicant.getAccountId()).isEqualTo(958103);
        assertThat(minor.getAccountId()).isEqualTo(958103);
        assertThat(applicant.getVersionNumber()).isEqualTo(7);
        assertThat(minor.getVersionNumber()).isEqualTo(7);
        assertThat(creditors.findMinorCreditorNoteTargetById(9007199254760003L).orElseThrow().getAccountId())
            .isEqualTo(9007199254760003L);
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void storesTheOriginalTextAndPostingMetadataUsingTheExistingSequence() {
        var input = new NoteInput().recordType(NoteAccountType.RESPONDENT_ACCOUNT).recordId("958001")
            .noteType(NoteInput.NoteTypeEnum.NT).noteText("  Please telephone.\n");
        var postedAt = LocalDateTime.of(2026, 12, 15, 10, 30, 0, 123456000);
        var entity = mapper.toEntity(input, "respondent_accounts", "958001",
            new MaintenanceUser(123L, "BUU-1", "David Morgan", "192.0.2.1"), postedAt);

        var saved = notes.saveAndFlush(entity);
        var stored = jdbc.queryForMap("SELECT * FROM public.notes WHERE note_id=?", saved.getNoteId());
        var response = mapper.toResponse(saved, NoteAccountType.RESPONDENT_ACCOUNT);

        assertThat(saved.getNoteId()).isPositive();
        assertThat(stored).containsEntry("note_type", "NT").containsEntry("note_text", "  Please telephone.\n")
            .containsEntry("associated_record_type", "respondent_accounts")
            .containsEntry("associated_record_id", "958001").containsEntry("posted_by", "BUU-1")
            .containsEntry("posted_by_name", "David Morgan");
        assertThat(jdbc.queryForObject("SELECT posted_date FROM notes WHERE note_id=?",
            LocalDateTime.class, saved.getNoteId())).isEqualTo(postedAt);
        assertThat(response.getNoteId()).isEqualTo(saved.getNoteId().toString());
        assertThatCode(() -> responses.validate(response)).doesNotThrowAnyException();
        assertThat(jdbc.queryForObject("SELECT note_text FROM notes WHERE note_type='MN' "
            + "AND associated_record_id='958001'", String.class)).isEqualTo("Imported maintenance note.");
        assertThat(jdbc.queryForObject("SELECT version_number FROM respondent_accounts "
            + "WHERE respondent_account_id=958001", Long.class)).isEqualTo(7);
    }
}
