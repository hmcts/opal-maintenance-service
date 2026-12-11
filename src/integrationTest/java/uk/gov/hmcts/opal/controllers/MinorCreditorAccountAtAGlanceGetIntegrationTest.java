package uk.gov.hmcts.opal.controllers;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.logging.AccountConsultationLoggingListener;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountAtAGlanceRepository;
import uk.gov.hmcts.opal.service.MinorCreditorAccountService;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;

@AutoConfigureMockMvc
@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false",
    "management.health.redis.enabled=false",
    "launchdarkly.enabled=true",
    "launchdarkly.sdk-key=synthetic-test-context",
    "spring.jpa.open-in-view=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts = "/db/account-details/provisional-minor-creditor-summary.sql",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Sql(scripts = "/db/account-details/provisional-minor-creditor-summary-data.sql",
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED,
        separator = ScriptUtils.EOF_STATEMENT_SEPARATOR))
class MinorCreditorAccountAtAGlanceGetIntegrationTest extends BaseIntegrationTest {

    private static final String PATH = "/minor-creditor-accounts/{id}/at-a-glance";
    private static final String FLAG = "release-1c-rm-account-details";
    private static final String PRIVATE = "SYNTHETIC_PRIVATE_NAME_BANK_NOTE_TOKEN_RAW_ERROR";
    private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private MinorCreditorAccountService service;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoSpyBean
    private MinorCreditorAccountAtAGlanceRepository repository;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;

    @BeforeEach
    void enableFeatureAndTransport() {
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        clearInvocations(repository, launchDarkly, logging);
    }


    @ParameterizedTest
    @ValueSource(longs = {951001L, 951002L, 951003L, 951004L, 951007L})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void returnsTheCompleteSummaryAndLogsOnlyReturnedIndividuals(long accountId) throws Exception {
        var before = jdbc.queryForMap("SELECT * FROM public.creditor_accounts WHERE creditor_account_id=?", accountId);

        assertThat(successfulGet(accountId)).isEqualTo(expectedBody(accountId));
        assertThat(jdbc.queryForMap("SELECT * FROM public.creditor_accounts WHERE creditor_account_id=?", accountId))
            .isEqualTo(before);
        verify(repository).findSummaries(accountId);
        verifyNoMoreInteractions(repository);
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));

        var expected = new java.util.HashMap<String, String>();
        if (accountId != 951002L && accountId != 951004L) {
            expected.put("View Account Details - Minor Creditor", Long.toString(accountId + 10));
        }
        if (accountId == 951001L || accountId == 951002L || accountId == 951007L) {
            expected.put("View Account Details - Respondent", "951111");
        }
        assertConsultations(expected);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void includesBothRespondentRestrictionFlagValuesWithoutTheReason(boolean restricted) throws Exception {
        jdbc.update("UPDATE public.parties SET restrict_personal_information=? WHERE party_id=951111", restricted);

        var body = successfulGet(951001L);

        assertThat(body.at("/respondent_individual_details/restrict_personal_information").asBoolean())
            .isEqualTo(restricted);
        assertThat(body.toString()).doesNotContain("restriction_reason", "SYNTHETIC_PRIVATE_REASON", "bank_details");
        assertThat(body.at("/party_details/individual_details").has("restrict_personal_information")).isFalse();
        assertConsultations(java.util.Map.of("View Account Details - Minor Creditor", "951011",
            "View Account Details - Respondent", "951111"));
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void distinctRespondentsReturnASafeProblemWithoutConsultation() throws Exception {
        assertProblem(mvc.perform(get(PATH, 951008L).with(authentication(token()))).andReturn(), 500);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void permissionDenialPrecedesStoredAmbiguity() throws Exception {
        var denied = DraftCasefileHttpFixture.token((short) 31114, 42L, "BUU-42", Set.of());

        assertProblem(mvc.perform(get(PATH, 951008L).with(authentication(denied))).andReturn(), 403);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void preservesBigintIdentityAndVersionAtTheHttpBoundary() throws Exception {
        jdbc.update("UPDATE public.creditor_accounts SET minor_creditor_party_id=NULL "
            + "WHERE creditor_account_id=951003");
        jdbc.update("UPDATE public.parties SET party_id=9007199254742995 WHERE party_id=951013");
        jdbc.update("UPDATE public.creditor_accounts SET creditor_account_id=9007199254742993,"
            + " minor_creditor_party_id=9007199254742995,version_number=9007199254742997"
            + " WHERE creditor_account_id=951003");
        try {
            var result = mvc.perform(get(PATH, 9007199254742993L).with(authentication(token())))
                .andExpect(status().isOk()).andExpect(header().string("ETag", "\"9007199254742997\"")).andReturn();
            var body = JSON.readTree(result.getResponse().getContentAsString());

            assertThat(body.get("creditor_account_id").asString()).isEqualTo("9007199254742993");
            assertThat(body.at("/party_details/party_id").asString()).isEqualTo("9007199254742995");
            assertThat(body.get("version_number").asString()).isEqualTo("9007199254742997");
            assertOneMinorCreditorConsultation("9007199254742995");
        } finally {
            jdbc.update("UPDATE public.creditor_accounts SET minor_creditor_party_id=NULL "
                + "WHERE creditor_account_id=9007199254742993");
            jdbc.update("UPDATE public.parties SET party_id=951013 WHERE party_id=9007199254742995");
            jdbc.update("UPDATE public.creditor_accounts SET creditor_account_id=951003,"
                + "minor_creditor_party_id=951013,version_number=7 WHERE creditor_account_id=9007199254742993");
        }
    }

    private void assertConsultations(java.util.Map<String, String> expected) {
        if (expected.isEmpty()) {
            verifyNoInteractions(logging);
            return;
        }
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, org.mockito.Mockito.times(expected.size())).personalDataAccessLogAsync(capture.capture());
        verifyNoMoreInteractions(logging);
        assertThat(capture.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactlyInAnyOrderElementsOf(expected.keySet());
        for (var log : capture.getAllValues()) {
            assertThat(log.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
            assertThat(log.getCreatedAt()).isEqualTo(NOW.atOffset(ZoneOffset.UTC));
            assertThat(log.getCreatedBy().getIdentifier()).isEqualTo("42");
            assertThat(log.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(log.getIpAddress()).isEqualTo("192.0.2.101");
            assertThat(log.getIndividuals()).singleElement().satisfies(identifier -> {
                assertThat(identifier.getIdentifier()).isEqualTo(expected.get(log.getBusinessIdentifier()));
                assertThat(identifier.getType().getType()).isEqualTo("RM_PARTY_ID");
            });
            assertThat(JSON.writeValueAsString(log))
                .doesNotContain("Helen", "Carter", "Daniel", "Hayes", "Orchard", "restriction", PRIVATE);
        }
    }

    private static JsonNode expectedBody(long accountId) {
        var body = (tools.jackson.databind.node.ObjectNode) JSON.readTree("""
            {"creditor_account_id":"951001","version_number":"7",
             "party_details":{"party_id":"951011","organisation":false,
                              "individual_details":{"title":"Mrs","forenames":"Helen","surname":"Carter"}},
             "address_details":{"address_line_1":"12 Orchard Way","address_line_2":"Cambridge","postcode":"CB2 1AB",
                                "country_id":"951901","country_name":"United Kingdom"},
             "respondent_account_id":"951101","respondent_account_number":"26000101A",
             "respondent_individual_details":{"title":"Mr","forenames":"Daniel","surname":"Hayes",
                                               "restrict_personal_information":false},
             "payout_status":{"payment_method":"BACS payments","payment_hold":false}}
            """);
        body.put("creditor_account_id", Long.toString(accountId));
        var party = (tools.jackson.databind.node.ObjectNode) body.get("party_details");
        party.put("party_id", Long.toString(accountId + 10));
        if (accountId == 951002L || accountId == 951004L) {
            party.put("organisation", true);
            party.remove("individual_details");
            party.putObject("organisation_details").put("organisation_name",
                accountId == 951002L ? "Meridian Support Foundation" : "Orchard Family Trust");
            var address = (tools.jackson.databind.node.ObjectNode) body.get("address_details");
            address.put("address_line_1", "24 rue des Lilas").put("address_line_2", "Lyon").put("postcode", "69003")
                .put("country_id", "951902").put("country_name", "France");
        } else if (accountId != 951001L) {
            var name = (tools.jackson.databind.node.ObjectNode) party.get("individual_details");
            name.put("title", accountId == 951003L ? "Mr" : "Ms")
                .put("forenames", accountId == 951003L ? "Samuel" : "Rachel")
                .put("surname", accountId == 951003L ? "Bennett" : "Collins");
        }
        if (accountId == 951003L || accountId == 951004L) {
            body.remove("respondent_account_id");
            body.remove("respondent_account_number");
            body.remove("respondent_individual_details");
        }
        if (accountId != 951001L && accountId != 951007L) {
            ((tools.jackson.databind.node.ObjectNode) body.get("payout_status"))
                .put("payment_method", "Cheque payments");
        }
        return body;
    }

    @ParameterizedTest
    @ValueSource(longs = {949999, 951005})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void unknownAndOtherCreditorTypesReturnNotFound(long accountId) throws Exception {
        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(token()))).andReturn(), 404);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "not-a-number", "9223372036854775808"})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void rejectsMalformedNonpositiveAndOverflowIdsBeforeReading(String accountId) throws Exception {
        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(token()))).andReturn(), 400);
        verifyNoInteractions(repository, logging);
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void missingAuthenticationReturnsUnauthorizedWithoutReading() throws Exception {
        assertProblem(mvc.perform(get(PATH, 951001L)).andReturn(), 401);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "wrong-unit", "permission-elsewhere"})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void requiresPermissionInTheStoredOwningBusinessUnit(String scenario) throws Exception {
        var auth = scenario.equals("missing")
            ? DraftCasefileHttpFixture.token((short) 31114, 42L, "BUU-42", Set.of())
            : DraftCasefileHttpFixture.token((short) 31115, SEARCH_AND_VIEW_ACCOUNTS);
        long accountId = scenario.equals("permission-elsewhere") ? 951006L : 951001L;
        if (scenario.equals("permission-elsewhere")) {
            auth = token();
        }

        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(auth))).andReturn(), 403);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "unavailable"})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void featureFlagUsesOneFalseDefaultEvaluationBeforeAnyAccountAccess(String state) throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false)))
            .thenAnswer(call -> state.equals("unavailable") ? call.getArgument(2) : false);

        var result = mvc.perform(get(PATH, 951001L).with(authentication(token())))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Feature Disabled")).andReturn();
        assertProblem(result, 404);
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
        verifyNoMoreInteractions(launchDarkly);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @CsvSource({"timeout,408", "unavailable,503", "unexpected,500"})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void readFailuresReturnSafeCorrelatedProblemsWithoutConsultation(String failure, int expected) throws Exception {
        RuntimeException exception = switch (failure) {
            case "timeout" -> new QueryTimeoutException(PRIVATE);
            case "unavailable" -> new DataAccessResourceFailureException(PRIVATE);
            default -> new IllegalStateException(PRIVATE);
        };
        doThrow(exception).when(repository).findSummaries(951001L);

        assertProblem(mvc.perform(get(PATH, 951001L).with(authentication(token()))).andReturn(), expected);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-version", "missing-party", "invalid-name"})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void malformedStoredSummaryFailsWithoutLogging(String variant) throws Exception {
        switch (variant) {
            case "missing-version" -> jdbc.update(
                "UPDATE public.creditor_accounts SET version_number=NULL WHERE creditor_account_id=951001");
            case "missing-party" -> jdbc.update(
                "UPDATE public.creditor_accounts SET minor_creditor_party_id=NULL WHERE creditor_account_id=951001");
            default -> jdbc.update("UPDATE public.parties SET surname=NULL WHERE party_id=951011");
        }

        assertProblem(mvc.perform(get(PATH, 951001L).with(authentication(token()))).andReturn(), 500);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/problem+json"})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void unsupportedAcceptReturnsNotAcceptableBeforeAccountAccess(String accept) throws Exception {
        assertProblem(mvc.perform(get(PATH, 951001L).with(authentication(token())).accept(accept)).andReturn(), 406);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"7\"", "W/\"7\""})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void unchangedConditionalGetHasNoPersonalDataBodyOrConsultation(String etag) throws Exception {
        mvc.perform(get(PATH, 951003L).with(authentication(token())).header("If-None-Match", etag))
            .andExpect(status().isNotModified()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(content().string(""));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void changedConditionalGetReturnsTheBodyAndConsultation() throws Exception {
        mvc.perform(get(PATH, 951003L).with(authentication(token())).header("If-None-Match", "\"6\""))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        assertOneMinorCreditorConsultation("951013");
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void headPreservesMetadataWithoutConsultation() throws Exception {
        // MockMvc retains the generated HEAD representation; the servlet container suppresses its wire body.
        mvc.perform(head(PATH, 951003L).with(authentication(token())))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void consultationWaitsForCommitAndIsSuppressedOnRollback(boolean rollback) {
        var attributes = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            var transaction = new TransactionTemplate(transactions);
            transaction.setReadOnly(true);
            transaction.executeWithoutResult(status -> {
                service.getAtAGlance(951003L);
                verifyNoInteractions(logging);
                if (rollback) {
                    status.setRollbackOnly();
                }
            });
            if (rollback) {
                verifyNoInteractions(logging);
            } else {
                assertOneMinorCreditorConsultation("951013");
            }
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.setRequestAttributes(attributes);
        }
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void failedHttpCompletionSuppressesTheCommittedConsultation() {
        var previous = RequestContextHolder.getRequestAttributes();
        var request = new MockHttpServletRequest("GET", "/minor-creditor-accounts/951003/at-a-glance");
        var response = new MockHttpServletResponse();
        var attributes = new ServletRequestAttributes(request, response);
        RequestContextHolder.setRequestAttributes(attributes);
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            service.getAtAGlance(951003L);
            verifyNoInteractions(logging);
            response.setStatus(500);
            attributes.requestCompleted();
            verifyNoInteractions(logging);
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.setRequestAttributes(previous);
        }
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void transportFailurePreservesSummaryAndEmitsOnlySafeDiagnostic(boolean throwsException) throws Exception {
        if (throwsException) {
            when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException(PRIVATE));
        } else {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        }
        var logger = (Logger) LoggerFactory.getLogger(AccountConsultationLoggingListener.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThat(successfulGet(951003L).get("version_number").asString()).isEqualTo("7");
            verify(repository).findSummaries(951003L);
            verifyNoMoreInteractions(repository);
            assertOneMinorCreditorConsultation("951013");
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
                assertThat(entry.getFormattedMessage())
                    .contains("publication failed", "View Account Details - Minor Creditor", "operation_id=")
                    .doesNotContain(PRIVATE, "Samuel", "Bennett", "12 Orchard Way");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private JsonNode successfulGet(long id) throws Exception {
        var result = mvc.perform(get(PATH, id).with(authentication(token())).header("X-User-IP", "192.0.2.101"))
            .andExpect(status().isOk()).andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(header().string("ETag", "\"7\""))
            .andReturn();
        return JSON.readTree(result.getResponse().getContentAsString());
    }

    private static OpalJwtAuthenticationToken token() {
        var permission = new Permission(SEARCH_AND_VIEW_ACCOUNTS.getId(), SEARCH_AND_VIEW_ACCOUNTS.getDescription());
        return DraftCasefileHttpFixture.token((short) 31114, 42L, "BUU-42", Set.of(permission));
    }

    private PersonalDataProcessingLogDetails assertOneMinorCreditorConsultation(String partyId) {
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(capture.capture());
        verifyNoMoreInteractions(logging);
        var log = capture.getValue();
        assertThat(log.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
        assertThat(log.getBusinessIdentifier()).isEqualTo("View Account Details - Minor Creditor");
        assertThat(log.getCreatedAt()).isEqualTo(NOW.atOffset(ZoneOffset.UTC));
        assertThat(log.getCreatedBy().getIdentifier()).isEqualTo("42");
        assertThat(log.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(log.getIndividuals()).singleElement().satisfies(identifier -> {
            assertThat(identifier.getIdentifier()).isEqualTo(partyId);
            assertThat(identifier.getType().getType()).isEqualTo("RM_PARTY_ID");
        });
        assertThat(JSON.writeValueAsString(log)).doesNotContain("Samuel", "Bennett", "12 Orchard Way", PRIVATE);
        return log;
    }

    private static void assertProblem(MvcResult result, int expectedStatus) throws Exception {
        var response = result.getResponse();
        assertThat(response.getStatus()).isEqualTo(expectedStatus);
        assertThat(response.getContentType()).startsWith(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
        assertThat(response.getHeader("ETag")).isNull();
        var problem = JSON.readTree(response.getContentAsString());
        assertThat(problem.get("status").asInt()).isEqualTo(expectedStatus);
        assertThat(problem.get("type").asString()).startsWith("https://hmcts.gov.uk/problems/");
        assertThat(problem.get("title").asString()).isNotBlank();
        assertThat(problem.get("detail").asString()).isNotBlank();
        assertThat(problem.get("instance").asString()).isNotBlank();
        assertThat(problem.get("operation_id").asString()).isEqualTo(response.getHeader("operation_id"));
        assertThat(response.getContentAsString()).doesNotContain(PRIVATE, "Samuel", "Bennett", "12 Orchard Way");
    }
}
