package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import jakarta.persistence.PersistenceException;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.params.provider.Arguments;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.InvalidDataAccessApiUsageException;
import org.springframework.dao.InvalidDataAccessResourceUsageException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.NoteRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.support.AccountNoteDatabaseFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static uk.gov.hmcts.opal.support.AccountNoteDatabaseFixture.OWNING_BU;
import static uk.gov.hmcts.opal.support.AccountNoteRequests.body;
import static uk.gov.hmcts.opal.support.AccountNoteRequests.token;
import static uk.gov.hmcts.opal.support.AccountNoteRequests.tokenWithAuthor;

@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false", "launchdarkly.enabled=true",
    "launchdarkly.sdk-key=test-account-notes"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class NotesIntegrationTest extends BaseIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Instant NOW = Instant.parse("2026-12-15T10:30:00.123456789Z");
    private static final String TEXT = "  Please telephone.\n";
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;
    @MockitoSpyBean
    private NoteRepository notes;
    @MockitoSpyBean
    private RespondentAccountWriteRepository respondents;
    private AccountNoteDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new AccountNoteDatabaseFixture(jdbc, transactions);
        fixture.prepare();
        when(launchDarkly.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), eq(false)))
            .thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @ParameterizedTest
    @CsvSource({"RESPONDENT_ACCOUNT,958001,respondent_accounts", "APPLICANT_ACCOUNT,958101,creditor_accounts",
        "MINOR_CREDITOR_ACCOUNT,958102,creditor_accounts"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void createsTheFullSavedRepresentationWithNotesPermissionAlone(NoteAccountType type, long id, String physical)
        throws Exception {
        var response = send(body(type, id, TEXT), "\"7\"");
        assertThat(response.getStatus()).isEqualTo(201);
        var result = JSON.readTree(response.getContentAsString());
        assertThat(result.size()).isEqualTo(8);
        assertThat(result.path("note_id").isString()).isTrue();
        assertThat(result.path("note_id").asString()).matches("[1-9][0-9]*");
        assertThat(result.path("record_type").asString()).isEqualTo(type.getValue());
        assertThat(result.path("record_id").asString()).isEqualTo(Long.toString(id));
        assertThat(result.path("note_type").asString()).isEqualTo("NT");
        assertThat(result.path("note_text").asString()).isEqualTo(TEXT);
        assertThat(result.path("posted_by").asString()).isEqualTo("BUU-1");
        assertThat(result.path("posted_by_name").asString()).isEqualTo("David Morgan");
        assertThat(result.path("posted_date").asString()).isEqualTo("2026-12-15T10:30:00.123456Z");
        assertThat(response.getHeader("ETag")).isNull();
        assertThat(response.getHeader("Location")).isNull();
        assertThat(jdbc.queryForObject("SELECT associated_record_type::text FROM notes WHERE note_id=?",
            String.class, Long.parseLong(result.path("note_id").asString()))).isEqualTo(physical);
        verify(logging).personalDataAccessLogAsync(any());
        verify(launchDarkly).boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), eq(false));
    }

    @ParameterizedTest
    @ValueSource(strings = {" ", "\t \n", "supplementary", "thousand-spaces"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void preservesWhitespaceAndUnicodeThroughBindingPersistenceAndResponse(String scenario) throws Exception {
        String text = switch (scenario) {
            case "supplementary" -> "😀".repeat(1000);
            case "thousand-spaces" -> " ".repeat(1000);
            default -> scenario;
        };
        var response = send(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, text), "\"7\"");
        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(JSON.readTree(response.getContentAsString()).path("note_text").asString()).isEqualTo(text);
        assertThat(jdbc.queryForObject("SELECT note_text FROM notes "
            + "WHERE note_type='NT' AND associated_record_id='958001'",
            String.class)).isEqualTo(text);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, 6, 7, 8, 11, 30, 31, 33})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void anotherPermissionCannotAuthoriseCreation(long permissionId) throws Exception {
        var response = mvc.perform(post("/notes").with(authentication(token(OWNING_BU, permissionId)))
            .header("Business-Unit-Id", OWNING_BU).header("If-Match", "\"7\"")
            .contentType("application/json").content(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, TEXT)))
            .andReturn().getResponse();
        assertProblem(response, 403);
        assertNoMutation();
    }

    @ParameterizedTest
    @ValueSource(strings = {"wrong-header", "permission-elsewhere"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void owningBusinessUnitCannotBeOverridden(String scenario) throws Exception {
        short header = scenario.equals("wrong-header") ? AccountNoteDatabaseFixture.OTHER_BU : OWNING_BU;
        var response = mvc.perform(post("/notes")
            .with(authentication(token(AccountNoteDatabaseFixture.OTHER_BU, 32)))
            .header("Business-Unit-Id", header).header("If-Match", "\"7\"").contentType("application/json")
            .content(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, TEXT))).andReturn().getResponse();
        assertProblem(response, 403);
        assertNoMutation();
    }

    @ParameterizedTest
    @ValueSource(strings = {"false", "unavailable"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void disabledOrUnavailableFlagBlocksBusinessReadsAndWrites(String mode) throws Exception {
        when(launchDarkly.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), eq(false)))
            .thenAnswer(call -> mode.equals("unavailable") ? call.getArgument(2) : false);
        var response = send(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, TEXT), "\"7\"");
        assertProblem(response, 404);
        assertThat(JSON.readTree(response.getContentAsString()).path("title").asString()).isEqualTo("Feature Disabled");
        verify(respondents, never()).findNoteTargetById(anyLong());
        verify(notes, never()).saveAndFlush(any());
        verify(launchDarkly).boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), eq(false));
        assertNoMutation();
    }

    @ParameterizedTest
    @CsvSource({"missing-version,400", "missing-bu,400", "weak-version,400", "overflow-version,400",
        "malformed,400", "overflow-id,400", "unknown,404", "missing-applicant,404", "wrong-minor-type,404",
        "stale,409", "unauthenticated,401", "accept,406", "media,415"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void commonHttpFailuresNeverSaveANote(String scenario, int expected) throws Exception {
        var type = switch (scenario) {
            case "missing-applicant" -> NoteAccountType.APPLICANT_ACCOUNT;
            case "wrong-minor-type" -> NoteAccountType.MINOR_CREDITOR_ACCOUNT;
            default -> NoteAccountType.RESPONDENT_ACCOUNT;
        };
        long id = switch (scenario) {
            case "unknown" -> 958099;
            case "missing-applicant" -> 958102;
            case "wrong-minor-type" -> 958104;
            default -> 958001;
        };
        var request = post("/notes").contentType("application/json").content(body(type, id, TEXT));
        if (!scenario.equals("unauthenticated")) {
            request.with(authentication(token(OWNING_BU, 32)));
        }
        if (!scenario.equals("missing-bu")) {
            request.header("Business-Unit-Id", OWNING_BU);
        }
        if (!scenario.equals("missing-version")) {
            request.header("If-Match", switch (scenario) {
                case "weak-version" -> "W/\"7\"";
                case "overflow-version" -> "\"9223372036854775808\"";
                case "stale" -> "\"6\"";
                default -> "\"7\"";
            });
        }
        if (scenario.equals("malformed")) {
            request.content("{invalid");
        } else if (scenario.equals("overflow-id")) {
            var json = (ObjectNode) JSON.readTree(body(type, id, TEXT));
            ((ObjectNode) json.get("note")).put("record_id", "9223372036854775808");
            request.content(JSON.writeValueAsBytes(json));
        } else if (scenario.equals("accept")) {
            request.accept("application/xml");
        } else if (scenario.equals("media")) {
            request.contentType("text/plain");
        }
        var response = mvc.perform(request).andReturn().getResponse();
        if (expected == 401) {
            assertThat(response.getStatus()).isEqualTo(401);
        } else {
            assertProblem(response, expected);
        }
        assertNoMutation();
    }

    @ParameterizedTest
    @ValueSource(strings = {"empty", "too-long", "nul", "null-text", "missing-text", "MN", "server-field"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void rejectedPayloadsNeverSaveOrExposeTheirContents(String scenario, CapturedOutput output) throws Exception {
        var payload = (ObjectNode) JSON.readTree(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, "PRIVATE_NOTE_TEXT"));
        var note = (ObjectNode) payload.get("note");
        switch (scenario) {
            case "empty" -> note.put("note_text", "");
            case "too-long" -> note.put("note_text", "X".repeat(1001));
            case "nul" -> note.put("note_text", "PRIVATE_NOTE_TEXT\u0000");
            case "null-text" -> note.putNull("note_text");
            case "missing-text" -> note.remove("note_text");
            case "MN" -> note.put("note_type", "MN");
            case "server-field" -> note.put("posted_by_name", "PRIVATE_AUTHOR_OVERRIDE");
            default -> throw new IllegalArgumentException(scenario);
        }
        var response = send(JSON.writeValueAsString(payload), "\"7\"");
        assertProblem(response, 400);
        assertThat(response.getContentAsString()).doesNotContain("PRIVATE_NOTE_TEXT", "PRIVATE_AUTHOR_OVERRIDE");
        assertThat(output.getAll()).doesNotContain("PRIVATE_NOTE_TEXT", "PRIVATE_AUTHOR_OVERRIDE");
        assertNoMutation();
    }

    @ParameterizedTest
    @MethodSource("databaseFailures")
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void databaseFailuresKeepSafeProblemDetailsAndRollback(
        RuntimeException failure, int expected, CapturedOutput output)
        throws Exception {
        doThrow(failure).when(notes).saveAndFlush(any());
        var response = send(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, "PRIVATE_NOTE_TEXT"), "\"7\"");
        assertProblem(response, expected);
        assertThat(response.getContentAsString()).doesNotContain("PRIVATE_NATIVE_SQL", "PRIVATE_NOTE_TEXT");
        assertThat(output.getAll()).doesNotContain("PRIVATE_NATIVE_SQL", "PRIVATE_NOTE_TEXT");
        assertNoMutation();
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void databaseBigintIdentifiersRemainStringsOverHttp() throws Exception {
        var response = send(body(NoteAccountType.RESPONDENT_ACCOUNT, 9007199254760001L, TEXT), "\"7\"");
        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(JSON.readTree(response.getContentAsString()).path("record_id").asString())
            .isEqualTo("9007199254760001");
    }

    @ParameterizedTest
    @ValueSource(strings = {"XX000", "42000"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void nativeDatabaseFailureIsRedactedAndTheNextSaveCanSucceed(String sqlState, CapturedOutput output)
        throws Exception {
        jdbc.execute("""
            CREATE FUNCTION public.po11796_reject_note() RETURNS trigger LANGUAGE plpgsql AS $trigger$
            BEGIN
                RAISE EXCEPTION 'PRIVATE_REAL_SQL: %%', NEW.note_text USING ERRCODE='%s';
            END;
            $trigger$;
            CREATE TRIGGER po11796_reject_note BEFORE INSERT ON public.notes
            FOR EACH ROW EXECUTE FUNCTION public.po11796_reject_note()
            """.formatted(sqlState));
        try {
            var response = send(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, "PRIVATE_NOTE_TEXT"), "\"7\"");
            assertProblem(response, 500);
            assertThat(response.getContentAsString()).doesNotContain("PRIVATE_REAL_SQL", "PRIVATE_NOTE_TEXT");
            assertThat(output.getAll()).doesNotContain("PRIVATE_REAL_SQL", "PRIVATE_NOTE_TEXT");
            assertNoMutation();
        } finally {
            jdbc.execute("DROP TRIGGER po11796_reject_note ON public.notes");
            jdbc.execute("DROP FUNCTION public.po11796_reject_note()");
        }
        assertThat(send(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, TEXT), "\"7\"").getStatus()).isEqualTo(201);
        verify(logging).personalDataAccessLogAsync(any());
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void failedCollectionTransportCannotUndoOrReplayTheSuccessfulPost(boolean throwsException, CapturedOutput output)
        throws Exception {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(call -> {
            if (throwsException) {
                throw new IllegalStateException("PRIVATE_TRANSPORT_PAYLOAD");
            }
            return false;
        });
        var response = send(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, "PRIVATE_NOTE_TEXT"), "\"7\"");
        assertThat(response.getStatus()).isEqualTo(201);
        assertThat(JSON.readTree(response.getContentAsString()).path("note_text").asString())
            .isEqualTo("PRIVATE_NOTE_TEXT");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notes "
            + "WHERE note_type='NT' AND associated_record_id='958001'",
            Long.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT version_number FROM respondent_accounts "
            + "WHERE respondent_account_id=958001",
            Long.class)).isEqualTo(8);
        verify(logging, times(1)).personalDataAccessLogAsync(any());
        assertThat(output.getAll()).doesNotContain("PRIVATE_TRANSPORT_PAYLOAD", "PRIVATE_NOTE_TEXT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"null-creditor", "negative", "maximum"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void invalidStoredVersionCannotBeInitialisedOrOverflowedByNoteCreation(String scenario) throws Exception {
        var type = scenario.equals("null-creditor")
            ? NoteAccountType.MINOR_CREDITOR_ACCOUNT : NoteAccountType.RESPONDENT_ACCOUNT;
        String table = scenario.equals("null-creditor") ? "creditor_accounts" : "respondent_accounts";
        String key = scenario.equals("null-creditor") ? "creditor_account_id" : "respondent_account_id";
        long id = scenario.equals("null-creditor") ? 958102 : 958001;
        Long version = scenario.equals("null-creditor") ? null : scenario.equals("maximum") ? Long.MAX_VALUE : -1L;
        jdbc.update("UPDATE " + table + " SET version_number=? WHERE " + key + "=?", version, id);
        var response = send(body(type, id, TEXT), scenario.equals("maximum") ? "\"9223372036854775807\"" : "\"7\"");
        assertProblem(response, 500);
        assertThat(jdbc.queryForObject("SELECT version_number FROM " + table + " WHERE " + key + "=?", Long.class, id))
            .isEqualTo(version);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notes "
            + "WHERE note_type='NT' AND associated_record_id=?",
            Long.class, Long.toString(id))).isZero();
        verify(logging, never()).personalDataAccessLogAsync(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"user-id", "name"})
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void oversizedServerPostingMetadataFailsWithoutLeakOrPartialSave(String field, CapturedOutput output)
        throws Exception {
        String userId = field.equals("user-id") ? "PRIVATE_BUU_" + "X".repeat(20) : "BUU-1";
        String name = field.equals("name") ? "PRIVATE_AUTHOR_" + "X".repeat(100) : "David Morgan";
        var response = mvc.perform(post("/notes").with(authentication(tokenWithAuthor(userId, name)))
            .header("Business-Unit-Id", OWNING_BU).header("If-Match", "\"7\"").contentType("application/json")
            .content(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, TEXT))).andReturn().getResponse();
        assertProblem(response, 500);
        assertThat(response.getContentAsString()).doesNotContain("PRIVATE_BUU_", "PRIVATE_AUTHOR_");
        assertThat(output.getAll()).doesNotContain("PRIVATE_BUU_", "PRIVATE_AUTHOR_");
        assertNoMutation();
    }

    @Test
    @JiraStory("PO-11796")
    @JiraEpic("PO-6507")
    void incrementsAnAccountVersionBeyondBrowserSafeIntegerPrecisionExactlyOnce() throws Exception {
        jdbc.update("UPDATE respondent_accounts SET version_number=9007199254760005 "
            + "WHERE respondent_account_id=958001");
        assertThat(send(body(NoteAccountType.RESPONDENT_ACCOUNT, 958001, TEXT), "\"9007199254760005\"").getStatus())
            .isEqualTo(201);
        assertThat(jdbc.queryForObject("SELECT version_number FROM respondent_accounts "
            + "WHERE respondent_account_id=958001",
            Long.class)).isEqualTo(9007199254760006L);
    }

    private MockHttpServletResponse send(String payload, String ifMatch) throws Exception {
        return mvc.perform(post("/notes").with(authentication(token(OWNING_BU, 32)))
            .header("Business-Unit-Id", OWNING_BU).header("If-Match", ifMatch)
            .contentType("application/json").content(payload)).andReturn().getResponse();
    }

    private void assertNoMutation() {
        assertThat(jdbc.queryForObject("SELECT count(*) FROM notes WHERE note_type='NT' "
            + "AND associated_record_id IN ('958001','958101','958102','958104')", Long.class)).isZero();
        assertThat(jdbc.queryForList("SELECT version_number FROM respondent_accounts "
            + "WHERE respondent_account_id IN (958001,958002)", Long.class)).containsOnly(7L);
        verify(logging, never()).personalDataAccessLogAsync(any());
    }

    private static void assertProblem(MockHttpServletResponse response, int status) throws Exception {
        assertThat(response.getStatus()).isEqualTo(status);
        assertThat(response.getContentType()).startsWith("application/problem+json");
        var problem = JSON.readTree(response.getContentAsString());
        assertThat(problem.path("status").asInt()).isEqualTo(status);
        assertThat(problem.path("operation_id").asString()).isNotBlank();
    }

    private static Stream<Arguments> databaseFailures() {
        return Stream.of(
            Arguments.of(new DataIntegrityViolationException("PRIVATE_NATIVE_SQL"), 409),
            Arguments.of(new JpaSystemException(new PersistenceException("PRIVATE_NATIVE_SQL")), 500),
            Arguments.of(new GenericJDBCException("PRIVATE_NATIVE_SQL",
                new SQLException("PRIVATE_NATIVE_SQL", "XX000")), 500),
            Arguments.of(new InvalidDataAccessResourceUsageException("PRIVATE_NATIVE_SQL",
                new SQLException("PRIVATE_NOTE_TEXT", "42000")), 500),
            Arguments.of(new InvalidDataAccessApiUsageException("PRIVATE_NATIVE_SQL",
                new SQLException("PRIVATE_NOTE_TEXT", "42000")), 500),
            Arguments.of(new QueryTimeoutException("PRIVATE_NATIVE_SQL"), 408),
            Arguments.of(new DataAccessResourceFailureException("PRIVATE_NATIVE_SQL"), 503));
    }
}
