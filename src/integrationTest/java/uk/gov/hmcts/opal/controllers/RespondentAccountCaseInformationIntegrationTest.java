package uk.gov.hmcts.opal.controllers;

import jakarta.persistence.EntityManager;
import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;
import uk.gov.hmcts.opal.exception.RespondentAccountAuditException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.gov.hmcts.opal.support.RespondentAccountCaseInformationDatabaseFixture;
import uk.gov.hmcts.opal.support.RespondentAccountSqlCaptureConfiguration;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.ArrayList;

import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;

@AutoConfigureMockMvc
@Import(RespondentAccountSqlCaptureConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true", "launchdarkly.sdk-key=test-case-info",
    "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RespondentAccountCaseInformationIntegrationTest extends BaseIntegrationTest {
    private static final String PATH = "/respondent-accounts/{id}";
    private static final String FLAG = "release-1c-rm-account-details";
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PRIVATE = "PRIVATE_CASE_INFORMATION_SENTINEL";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private RespondentAccountSqlCaptureConfiguration.StatementCapture statements;
    @MockitoSpyBean
    private RespondentAccountAuditRepository audit;
    @MockitoSpyBean
    private RespondentAccountWriteRepository accounts;
    @MockitoSpyBean
    private RespondentAccountResponseValidator responses;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;

    @BeforeEach
    void prepare() {
        new RespondentAccountCaseInformationDatabaseFixture(dataSource, jdbc, transactions).reset();
        when(clock.instant()).thenReturn(Instant.parse("2026-12-03T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        statements.clear();
    }

    @AfterEach
    void cleanupFailures() {
        jdbc.execute("DROP TRIGGER IF EXISTS p11801_failure ON public.respondent_accounts");
        jdbc.execute("DROP TRIGGER IF EXISTS p11801_failure ON public.respondent_account_parties");
        jdbc.execute("DROP TRIGGER IF EXISTS p11801_failure ON public.amendments");
        jdbc.execute("DROP FUNCTION IF EXISTS public.p11801_failure()");
        // Catalogue-failure scenarios must not poison the next request's guarded shared test provider.
        jdbc.update("DELETE FROM amendment_fields WHERE field_code=155 AND data_item='Account comment'");
        jdbc.update("INSERT INTO amendment_fields VALUES (55,'Account comment') ON CONFLICT (field_code) DO NOTHING");
    }

    @ParameterizedTest
    @ValueSource(strings = {"REMO In", "REMO Out", "REMO Out (CMS)"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void savesEachKnownCaseTypeWithoutChangingOtherGroups(String type) throws Exception {
        jdbc.update("UPDATE respondent_accounts SET casefile_type=?::t_casefile_type_enum"
            + " WHERE respondent_account_id=930001",
            "REMO In".equals(type) ? "REMO Out" : "REMO In");
        var party = jdbc.queryForMap("SELECT * FROM parties WHERE party_id=930011");
        mvc.perform(request().content(JSON.createObjectNode().put("case_type", type).toString()))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath("$.case_type").value(type)).andExpect(jsonPath("$.account_comment").doesNotExist())
            .andExpect(jsonPath("$.authority").doesNotExist()).andExpect(jsonPath("$.version_number").value("8"));
        assertThat(root().get("account_comment")).isEqualTo("Please quote the case reference.");
        assertThat(root().get("remo_reference")).isEqualTo("FR/2026/00482");
        assertThat(jdbc.queryForMap("SELECT * FROM parties WHERE party_id=930011")).isEqualTo(party);
        assertThat(codes()).containsExactly(54);
        verify(logging).personalDataAccessLogAsync(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Please send correspondence by post.", "  Retain supplied spacing.  "})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void savesOrClearsCommentAndPreservesUnselectedGroups(String comment) throws Exception {
        mvc.perform(request().content(JSON.createObjectNode().put("account_comment", comment).toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.account_comment").value(comment))
            .andExpect(jsonPath("$.case_type").doesNotExist()).andExpect(header().string("ETag", "\"8\""));
        assertThat(root().get("account_comment")).isEqualTo(comment.isEmpty() ? null : comment);
        assertThat(root().get("casefile_type").toString()).isEqualTo("REMO In");
        assertThat(codes()).containsExactly(55);
        assertThat(jdbc.queryForObject("SELECT old_value FROM amendments", String.class))
            .isEqualTo("Please quote the case reference.");
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void changesAuthorityAndBothReferencesTogetherRetainingRelationshipAndMaster() throws Exception {
        var master = jdbc.queryForList("SELECT * FROM major_creditors ORDER BY major_creditor_id");
        mvc.perform(request().content(authority("931202", "FR/2026/00991", "CA/2026/00315")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.authority.central_authority_name")
                .value("Lyon Central Authority"))
            .andExpect(jsonPath("$.authority.central_authority_id").value("931202"));
        assertThat(jdbc.queryForObject("SELECT associated_account_id FROM respondent_account_parties "
            + " WHERE respondent_account_party_id=931101", Long.class)).isEqualTo(931202L);
        assertThat(jdbc.queryForList("SELECT * FROM major_creditors ORDER BY major_creditor_id")).isEqualTo(master);
        assertThat(codes()).containsExactly(56, 57, 58);
        assertThat(jdbc.queryForObject("SELECT old_value FROM amendments WHERE field_code=58", String.class))
            .isEqualTo("Paris Central Authority");
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void removesOnlyAssociationWhenReferencesAreCarriedForward() throws Exception {
        mvc.perform(request().content(authority(null, "FR/2026/00482", "CA/2026/01842")))
            .andExpect(status().isOk()).andExpect(jsonPath("$.authority.central_authority_name").doesNotExist())
            .andExpect(jsonPath("$.authority.remo_reference").value("FR/2026/00482"));
        assertThat(codes()).containsExactly(58);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM respondent_account_parties "
            + " WHERE respondent_account_id=930001 AND association_type='Central Authority'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM major_creditors WHERE major_creditor_id=931201",
            Integer.class)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,true", "true,true"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void explicitlyClearsEitherOrBothReferences(boolean clearRemo, boolean clearCa) throws Exception {
        mvc.perform(request().content(authority("931201", clearRemo ? null : "FR/2026/00482",
            clearCa ? null : "CA/2026/01842"))).andExpect(status().isOk())
            .andExpect(jsonPath("$.authority.central_authority_name").value("Paris Central Authority"));
        assertThat(root().get("remo_reference")).isEqualTo(clearRemo ? null : "FR/2026/00482");
        assertThat(root().get("ca_reference")).isEqualTo(clearCa ? null : "CA/2026/01842");
        assertThat(codes()).hasSize((clearRemo ? 1 : 0) + (clearCa ? 1 : 0));
    }

    @ParameterizedTest
    @ValueSource(strings = {"{\"case_type\":\"REMO In\"}",
        "{\"account_comment\":\"Please quote the case reference.\"}",
        "{\"authority\":{\"central_authority_id\":\"931201\",\"remo_reference\":\"FR/2026/00482\","
            + "\"ca_reference\":\"CA/2026/01842\"}}"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void unchangedEditorsPreserveVersionHistoryTimestampsAndLogging(String body) throws Exception {
        var before = state();
        mvc.perform(request().content(body)).andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        assertThat(state()).isEqualTo(before);
        assertThat(statements.accountSelects()).hasSize(1);
        assertThat(statements.accountUpdates()).isEmpty();
        verify(audit, never()).initialise(any(Long.class));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @CsvSource({"account_comment,Please quote the case reference.", "case_type,REMO In"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void unchangedCommentAndCaseTypeDoNotReadAuthorityRelationships(String property, String value) throws Exception {
        jdbc.update("INSERT INTO respondent_account_parties VALUES (931102,930001,931202,'Central Authority')");
        var before = state();

        mvc.perform(request().content(JSON.createObjectNode().put(property, value).toString()))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$." + property).value(value));

        assertThat(state()).isEqualTo(before);
        assertThat(statements.accountSelects()).hasSize(1).allSatisfy(sql ->
            assertThat(sql).doesNotContain("major_creditors", "'Central Authority'"));
        verifyNoInteractions(audit, logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"931203", "931204", "931205", "999999", "9223372036854775808"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void invalidAuthorityDoesNotChangeAnything(String id) throws Exception {
        var before = state();
        mvc.perform(request().content(authority(id, null, null))).andExpect(status().isBadRequest());
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"{}", "{\"case_type\":\"Unknown\"}", "{\"authority\":{}}",
        "{\"account_comment\":null}", "{\"case_type\":\"REMO In\",\"account_comment\":\"Text\"}"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void invalidRequestIs400WithNoDataOrLoggingEffects(String body) throws Exception {
        var before = state();
        mvc.perform(request().content(body)).andExpect(status().isBadRequest())
            .andExpect(header().doesNotExist("ETag"));
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void staleNoOpIs409AndFlagDisabledMakesNoAccountRead() throws Exception {
        mvc.perform(request("6").content("{\"case_type\":\"REMO In\"}"))
            .andExpect(status().isConflict());
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(false);
        mvc.perform(request().content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().isNotFound());
        assertThat(statements.accountSelects()).hasSize(1);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"flush", "association", "finalise", "commit"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void rawDatabaseDiagnosticsCannotEscapeAndEveryStageRollsBack(String stage, CapturedOutput output)
        throws Exception {
        String privateReference = "PRIVATE_REF_11801";
        jdbc.update("UPDATE respondent_accounts SET account_comment=?, remo_reference=? "
            + "WHERE respondent_account_id=930001",
            PRIVATE + "_OLD", privateReference);
        String table = switch (stage) {
            case "finalise" -> "amendments";
            case "association" -> "respondent_account_parties";
            default -> "respondent_accounts";
        };
        String detail = switch (stage) {
            case "association" -> "(SELECT concat(account_comment, ' ', remo_reference) FROM respondent_accounts "
                + "WHERE respondent_account_id=NEW.respondent_account_id)";
            case "finalise" -> "concat(NEW.old_value, ' ', NEW.new_value)";
            default -> "concat(NEW.account_comment, ' ', NEW.remo_reference)";
        };
        // Model PostgreSQL diagnostics containing the synthetic field values, rather than an arbitrary marker message.
        jdbc.execute("CREATE FUNCTION public.p11801_failure() RETURNS trigger LANGUAGE plpgsql AS $$ "
            + "BEGIN RAISE EXCEPTION 'Synthetic database write failure' USING DETAIL = " + detail + "; END; $$");
        jdbc.execute("CREATE " + ("commit".equals(stage) ? "CONSTRAINT " : "")
            + "TRIGGER p11801_failure AFTER " + ("finalise".equals(stage) ? "INSERT" : "UPDATE")
            + " ON public." + table + ("commit".equals(stage) ? " DEFERRABLE INITIALLY DEFERRED" : "")
            + " FOR EACH ROW EXECUTE FUNCTION public.p11801_failure()");
        final var before = state();
        String body = "association".equals(stage) ? authority("931202", "FR/2026/00991", "CA/2026/00315")
            : "{\"account_comment\":\"" + PRIVATE + "_NEW\"}";
        var result = mvc.perform(request().content(body))
            .andExpect(status().isInternalServerError()).andExpect(header().doesNotExist("ETag"))
            .andReturn().getResponse();
        assertThat(result.getContentAsString()).doesNotContain(PRIVATE, privateReference);
        String operationId = JSON.readTree(result.getContentAsString()).path("operation_id").asText();
        assertThat(operationId).isNotBlank();
        assertThat(output.getAll()).contains("Error ID " + operationId).doesNotContain(PRIVATE, privateReference);
        if (!"finalise".equals(stage)) {
            assertThat(output.getAll()).contains("sql_state=P0001");
        }
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(ints = {31003, 31004})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void permissionMustBelongToTheStoredBusinessUnit(int businessUnit) throws Exception {
        var token = businessUnit == 31003 ? DraftCasefileHttpFixture.token((short) businessUnit)
            : DraftCasefileHttpFixture.token((short) businessUnit, ACCOUNT_MAINTENANCE);
        var before = state();
        mvc.perform(request().with(authentication(token)).header("Business-Unit-Id", businessUnit)
            .content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().isForbidden()).andExpect(jsonPath("$.account_comment").doesNotExist());
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void unavailableFlagUsesFalseFallbackBeforeAccountAccess() throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false)))
            .thenAnswer(call -> call.getArgument(2));
        mvc.perform(request().content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().isNotFound());
        assertThat(statements.accountSelects()).isEmpty();
        verify(accounts, never()).findById(any(Long.class));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void delegatesAuthenticationAndMediaNegotiationToTheExistingFramework() throws Exception {
        String body = "{\"account_comment\":\"Updated comment\"}";
        mvc.perform(patch(PATH, 930001).contentType("application/json").content(body))
            .andExpect(status().isUnauthorized());
        mvc.perform(request().accept("application/xml").content(body)).andExpect(status().isNotAcceptable());
        mvc.perform(request().contentType("text/plain").content(body)).andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "7", "W/\"7\"", "*", "\"7\",\"8\"", "\"9223372036854775808\""})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void malformedVersionHeadersAre400(String value) throws Exception {
        mvc.perform(request().with(servlet -> {
            servlet.removeHeader("If-Match");
            if (!value.isEmpty()) {
                servlet.addHeader("If-Match", value);
            }
            return servlet;
        }).content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().isBadRequest()).andExpect(header().doesNotExist("ETag"));
        assertThat(root().get("version_number")).isEqualTo(7L);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void commentLimitAndRawBodyLimitAreIndependent() throws Exception {
        String comment = "C".repeat(1000);
        mvc.perform(request().content(JSON.createObjectNode().put("account_comment", comment).toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.account_comment").value(comment));
        assertThat(jdbc.queryForObject("SELECT new_value FROM amendments WHERE field_code=55", String.class))
            .isEqualTo(comment);
        mvc.perform(request("8").content(JSON.createObjectNode().put("account_comment", "C".repeat(1001)).toString()))
            .andExpect(status().isBadRequest());
        mvc.perform(request("8").content("{\"account_comment\":\"" + "C".repeat(1048576) + "\"}"))
            .andExpect(status().isPayloadTooLarge());
        assertThat(root().get("version_number")).isEqualTo(8L);
        verify(logging).personalDataAccessLogAsync(any());
    }

    @ParameterizedTest
    @CsvSource({"account_comment,1000,55", "remo_reference,20,56", "ca_reference,50,57"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void unicodeTextRoundTripsAtItsCharacterLimitWithoutLoggingValues(
        String property, int limit, int amendmentCode, CapturedOutput output
    ) throws Exception {
        String marker = "PRIVATE_UNICODE_";
        String text = marker + "😀".repeat(limit - marker.length());
        var body = JSON.createObjectNode();
        var editor = property.equals("account_comment") ? body
            : body.putObject("authority").put("central_authority_id", "931201")
                .put("remo_reference", "FR/2026/00482").put("ca_reference", "CA/2026/01842");
        editor.put(property, text);
        String responsePath = property.equals("account_comment") ? "$.account_comment" : "$.authority." + property;

        mvc.perform(request().content(body.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath(responsePath).value(text))
            .andExpect(header().string("ETag", "\"8\""));
        assertThat(root().get(property)).isEqualTo(text);
        assertThat(jdbc.queryForObject("SELECT new_value FROM amendments WHERE field_code=?", String.class,
            amendmentCode)).isEqualTo(text);

        editor.put(property, text + "😀");
        var rejected = mvc.perform(request("8").content(body.toString()))
            .andExpect(status().isBadRequest()).andReturn();
        assertThat(rejected.getResponse().getContentAsString()).doesNotContain(marker);
        assertThat(output.getAll()).doesNotContain(marker);
        assertThat(root().get(property)).isEqualTo(text);
        assertThat(root().get("version_number")).isEqualTo(8L);
        assertThat(codes()).containsExactly(amendmentCode);
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void migratedNullCaseTypeIsPreservedByCommentThenCanBeSetToKnownValue() throws Exception {
        boolean originallyNotNull = Boolean.TRUE.equals(jdbc.queryForObject("SELECT attnotnull FROM pg_attribute "
            + " WHERE attrelid='public.respondent_accounts'::regclass AND attname='casefile_type'", Boolean.class));
        jdbc.execute("ALTER TABLE respondent_accounts ALTER COLUMN casefile_type DROP NOT NULL");
        try {
            jdbc.update("UPDATE respondent_accounts SET casefile_type=NULL WHERE respondent_account_id=930001");
            mvc.perform(request().content("{\"account_comment\":\"Updated comment\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.case_type").doesNotExist());
            assertThat(root().get("casefile_type")).isNull();
            mvc.perform(request("8").content("{\"case_type\":\"REMO Out\"}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.version_number").value("9"));
        } finally {
            jdbc.update("UPDATE respondent_accounts SET casefile_type='REMO In' "
                + " WHERE respondent_account_id=930001 AND casefile_type IS NULL");
            if (originallyNotNull) {
                jdbc.execute("ALTER TABLE respondent_accounts ALTER COLUMN casefile_type SET NOT NULL");
            }
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"initialise", "finalise", "version", "response", "missing-mapping", "duplicate-mapping"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void failuresAcrossTheWholeSaveRollbackDataHistoryAndVersion(String stage) throws Exception {
        int expectedStatus = 500;
        switch (stage) {
            case "initialise" -> doThrow(new IllegalStateException("Audit unavailable"))
                .when(audit).initialise(930001L);
            case "finalise" -> doThrow(new IllegalStateException("Audit failed"))
                .when(audit).finalise(eq(930001L), eq((short) 31003), any(String.class));
            case "version" -> {
                doThrow(new ObjectOptimisticLockingFailureException(RespondentAccountEntity.class, 930001L))
                    .when(accounts).advanceVersionIfCurrent(930001L, 7);
                expectedStatus = 409;
            }
            case "response" -> doThrow(new IllegalStateException("Invalid saved response"))
                .when(responses).validate(any(RespondentAccountUpdateResponse.class));
            case "missing-mapping" -> jdbc.update("DELETE FROM amendment_fields WHERE field_code=55");
            case "duplicate-mapping" -> jdbc.update("INSERT INTO amendment_fields VALUES (155,'Account comment')");
            default -> throw new AssertionError("Unknown failure stage");
        }
        var before = state();
        var result = mvc.perform(request().content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().is(expectedStatus)).andExpect(header().doesNotExist("ETag"))
            .andReturn();
        if (stage.equals("missing-mapping") || stage.equals("duplicate-mapping")) {
            // The repository proxy must retain the audit category; unchanged versions still produce 500.
            assertThat(result.getResolvedException()).isInstanceOf(RespondentAccountAuditException.class)
                .hasNoCause();
        }
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @CsvSource({"timeout,408", "unavailable,503"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void recognizedInfrastructureErrorsStaySafeAndKeepTheirStatus(String failure, int status,
                                                                  CapturedOutput output) throws Exception {
        var exception = "timeout".equals(failure) ? new QueryTimeoutException(PRIVATE)
            : new DataAccessResourceFailureException(PRIVATE);
        doThrow(exception).when(audit).finalise(eq(930001L), eq((short) 31003), any(String.class));
        var before = state();
        var result = mvc.perform(request().content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().is(status)).andReturn().getResponse();
        assertThat(result.getContentAsString()).doesNotContain(PRIVATE);
        assertThat(output.getAll()).doesNotContain(PRIVATE);
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void afterCommitPublicationFailuresPreserveTheSavedResponse(boolean throwsException, CapturedOutput output)
        throws Exception {
        if (throwsException) {
            when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException(PRIVATE));
        } else {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        }
        mvc.perform(request().content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"8\""));
        assertThat(root().get("account_comment")).isEqualTo("Updated comment");
        assertThat(codes()).containsExactly(55);
        assertThat(output.getAll()).contains("Amend Case Information - Respondent", "operation_id=")
            .doesNotContain(PRIVATE, "Updated comment");
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void exactLoggingMetadataIsPublishedOnlyWhenAnotherConnectionCanSeeCommittedData() throws Exception {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(call -> {
            try (var connection = dataSource.getConnection();
                 var statement = connection.createStatement();
                 var result = statement.executeQuery("SELECT version_number FROM respondent_accounts "
                     + " WHERE respondent_account_id=930001")) {
                assertThat(result.next()).isTrue();
                assertThat(result.getLong(1)).isEqualTo(8L);
            }
            return true;
        });
        mvc.perform(request().content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().isOk());
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(capture.capture());
        var event = capture.getValue();
        assertThat(event.getBusinessIdentifier()).isEqualTo("Amend Case Information - Respondent");
        assertThat(event.getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(event.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(event.getCreatedAt().toInstant()).isEqualTo(Instant.parse("2026-12-03T12:00:00Z"));
        assertThat(event.getIndividuals()).hasSize(1).allSatisfy(id -> {
            assertThat(id.getIdentifier()).isEqualTo("930011");
            assertThat(id.getType().getType()).isEqualTo("RM_PARTY_ID");
        });
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void existingFullPutCanSaveWhileCaseInformationIsPopulated() throws Exception {
        var body = uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementRequests.json();
        ((tools.jackson.databind.node.ObjectNode) body.at("/respondent_account_party/individual_details"))
            .put("surname", "Wilson");
        mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put(
            "/respondent-accounts/930001/respondent-account-party")
            .with(authentication(DraftCasefileHttpFixture.token((short) 31003, ACCOUNT_MAINTENANCE)))
            .contentType("application/json").accept("application/json").header("If-Match", "\"7\"")
            .content(body.toString())).andExpect(status().isOk());
        assertThat(root().get("account_comment")).isEqualTo("Please quote the case reference.");
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void auditAndJpaUseOneConnectionWithFlushedDataBeforeHistoryAndVersion() throws Exception {
        final var order = new ArrayList<String>();
        final var pids = new ArrayList<Integer>();
        final var repositoryDelegate = mockingDetails(accounts).getMockCreationSettings().getDefaultAnswer();
        doAnswer(call -> {
            order.add("initialise");
            pids.add(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            int jpaPid = (Integer) entityManager.createNativeQuery("SELECT pg_backend_pid()", Integer.class)
                .getSingleResult();
            pids.add(jpaPid);
            return call.callRealMethod();
        }).when(audit).initialise(930001L);
        doAnswer(call -> {
            order.add("finalise");
            assertThat(root().get("account_comment")).isEqualTo("Updated comment");
            assertThat(root().get("version_number")).isEqualTo(7L);
            pids.add(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            return call.callRealMethod();
        }).when(audit).finalise(eq(930001L), eq((short) 31003), any(String.class));
        doAnswer(call -> {
            order.add("version");
            assertThat(codes()).containsExactly(55);
            pids.add(jdbc.queryForObject("SELECT pg_backend_pid()", Integer.class));
            return repositoryDelegate.answer(call);
        }).when(accounts).advanceVersionIfCurrent(930001L, 7);
        mvc.perform(request().content("{\"account_comment\":\"Updated comment\"}"))
            .andExpect(status().isOk());
        assertThat(order).containsExactly("initialise", "finalise", "version");
        assertThat(pids).hasSize(4).containsOnly(pids.getFirst());
    }

    @ParameterizedTest
    @ValueSource(strings = {"duplicate-respondent", "duplicate-authority", "missing-respondent"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void invalidStoredRelationshipsDoNotSelectArbitraryRows(String scenario) throws Exception {
        switch (scenario) {
            case "duplicate-respondent" -> jdbc.update(
                "INSERT INTO respondent_account_parties VALUES (931102,930001,930012,'Respondent')");
            case "duplicate-authority" -> jdbc.update(
                "INSERT INTO respondent_account_parties VALUES (931102,930001,931202,'Central Authority')");
            case "missing-respondent" -> jdbc.update(
                "DELETE FROM respondent_account_parties WHERE respondent_account_party_id=930101");
            default -> throw new AssertionError("Unknown stored state");
        }
        final var before = state();
        String body = "duplicate-authority".equals(scenario)
            ? authority("931201", "FR/2026/00482", "CA/2026/01842") : "{\"account_comment\":\"Updated comment\"}";
        mvc.perform(request().content(body))
            .andExpect(status().is("missing-respondent".equals(scenario) ? 404 : 500));
        assertThat(state()).isEqualTo(before);
        verify(audit, never()).initialise(any(Long.class));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @CsvSource({"account_comment,Updated comment", "case_type,REMO Out"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void auditStillRejectsDuplicateAuthoritiesForChangedCommentAndCaseType(String property, String value)
        throws Exception {
        jdbc.update("INSERT INTO respondent_account_parties VALUES (931102,930001,931202,'Central Authority')");
        var before = state();

        mvc.perform(request().content(JSON.createObjectNode().put(property, value).toString()))
            .andExpect(status().isInternalServerError()).andExpect(header().doesNotExist("ETag"));

        assertThat(state()).isEqualTo(before);
        assertThat(statements.accountSelects()).allSatisfy(sql ->
            assertThat(sql).doesNotContain("major_creditors", "'Central Authority'"));
        verify(audit).initialise(930001L);
        verify(audit, never()).finalise(any(Long.class), any(Short.class), any(String.class));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @CsvSource({"account_comment,Updated comment,true,55", "case_type,REMO Out,true,54",
        "account_comment,Please quote the case reference.,false,55", "case_type,REMO In,false,54"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void unrelatedEditorsCanSaveWithDanglingAuthority(
        String property, String value, boolean changed, int amendmentCode
    ) throws Exception {
        jdbc.update("UPDATE respondent_account_parties SET associated_account_id=999999 "
            + "WHERE respondent_account_party_id=931101");
        var authorityBefore = jdbc.queryForMap(
            "SELECT * FROM respondent_account_parties WHERE respondent_account_party_id=931101");
        String version = changed ? "8" : "7";

        mvc.perform(request().content(JSON.createObjectNode().put(property, value).toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$." + property).value(value))
            .andExpect(header().string("ETag", "\"" + version + "\""));
        assertThat(root().get(property.equals("case_type") ? "casefile_type" : property).toString()).isEqualTo(value);
        assertThat(jdbc.queryForMap(
            "SELECT * FROM respondent_account_parties WHERE respondent_account_party_id=931101"))
            .isEqualTo(authorityBefore);
        if (changed) {
            assertThat(codes()).containsExactly(amendmentCode);
            verify(logging).personalDataAccessLogAsync(any());
        } else {
            assertThat(codes()).isEmpty();
            verifyNoInteractions(logging);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"clear", "replace", "references"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void authorityEditsRejectDanglingExistingAuthority(String edit) throws Exception {
        jdbc.update("UPDATE respondent_account_parties SET associated_account_id=999999 "
            + "WHERE respondent_account_party_id=931101");
        var before = state();
        String body = switch (edit) {
            case "clear" -> authority(null, "FR/2026/00482", "CA/2026/01842");
            case "replace" -> authority("931202", "FR/2026/00482", "CA/2026/01842");
            case "references" -> authority("999999", "FR/2026/00991", "CA/2026/01842");
            default -> throw new AssertionError("Unknown Authority edit");
        };

        mvc.perform(request().content(body)).andExpect(status().isInternalServerError());
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
        verify(audit, never()).initialise(any(Long.class));
    }

    private MockHttpServletRequestBuilder request() {
        return request("7");
    }

    private MockHttpServletRequestBuilder request(String version) {
        return patch(PATH, 930001).with(authentication(DraftCasefileHttpFixture.token((short) 31003,
            ACCOUNT_MAINTENANCE))).contentType("application/json").accept("application/json")
            .header("If-Match", "\"" + version + "\"");
    }

    private static String authority(String id, String remo, String ca) {
        var body = JSON.createObjectNode();
        body.putObject("authority").put("central_authority_id", id).put("remo_reference", remo).put("ca_reference", ca);
        return body.toString();
    }

    private Map<String, Object> root() {
        return jdbc.queryForMap("SELECT * FROM respondent_accounts WHERE respondent_account_id=930001");
    }

    private java.util.List<Integer> codes() {
        return jdbc.queryForList("SELECT field_code::integer FROM amendments ORDER BY field_code", Integer.class);
    }

    private Map<String, Object> state() {
        return Map.of("root", root(), "associations", jdbc.queryForList("SELECT * FROM respondent_account_parties "
            + " WHERE respondent_account_id=930001 ORDER BY respondent_account_party_id"),
            "party", jdbc.queryForMap("SELECT * FROM parties WHERE party_id=930011"),
            "history", jdbc.queryForList("SELECT * FROM amendments ORDER BY amendment_id"));
    }
}
