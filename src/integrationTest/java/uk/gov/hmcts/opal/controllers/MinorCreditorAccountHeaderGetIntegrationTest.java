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
import uk.gov.hmcts.opal.repository.MinorCreditorAccountHeaderRepository;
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
@Sql(scripts = "/db/account-details/provisional-minor-creditor-header.sql",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Sql(scripts = {"/db/account-details/provisional-minor-creditor-header-bigint-cleanup.sql",
    "/db/account-details/provisional-minor-creditor-header-data.sql"},
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED,
        separator = ScriptUtils.EOF_STATEMENT_SEPARATOR))
class MinorCreditorAccountHeaderGetIntegrationTest extends BaseIntegrationTest {

    private static final String PATH = "/minor-creditor-accounts/{id}/header-summary";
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
    private MinorCreditorAccountHeaderRepository repository;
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

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void returnsIndividualHeaderWithoutWritesAndLogsOnlyTheMinorCreditorDespiteApplicantLink() throws Exception {
        var accountBefore = jdbc.queryForMap("SELECT * FROM public.creditor_accounts WHERE creditor_account_id=940001");
        var partyBefore = jdbc.queryForMap("SELECT * FROM public.parties WHERE party_id=940011");
        assertThat(jdbc.queryForObject("SELECT associated_account_id FROM public.respondent_account_parties "
            + "WHERE respondent_account_party_id=940201 AND association_type='Applicant'", Long.class))
            .isEqualTo(940001L);

        var response = successfulGet(940001L);

        assertThat(response.get("creditor_account_id").asString()).isEqualTo("940001");
        assertThat(response.get("account_number").asString()).isEqualTo("26000001D");
        assertThat(response.get("account_type").asString()).isEqualTo("Minor creditor");
        assertThat(response.get("version_number").asString()).isEqualTo("7");
        assertThat(response.at("/business_unit/business_unit_id").asInt()).isEqualTo(31004);
        assertThat(response.at("/business_unit/business_unit_code").asString()).isEqualTo("MC01");
        assertThat(response.at("/business_unit/business_unit_name").asString())
            .isEqualTo("Example Minor Creditor Unit");
        assertThat(response.at("/party_details/individual_details/title").asString()).isEqualTo("Ms");
        assertThat(response.at("/party_details/individual_details/forenames").asString()).isEqualTo("Sarah");
        assertThat(response.at("/party_details/individual_details/surname").asString()).isEqualTo("Walker");
        assertThat(response.get("party_details").size()).isEqualTo(3);
        assertThat(response.get("payment_hold").asBoolean()).isFalse();
        assertThat(response.get("awaiting_payout").asDecimal()).isEqualByComparingTo("125.35");
        assertThat(jdbc.queryForMap("SELECT * FROM public.creditor_accounts WHERE creditor_account_id=940001"))
            .isEqualTo(accountBefore);
        assertThat(jdbc.queryForMap("SELECT * FROM public.parties WHERE party_id=940011")).isEqualTo(partyBefore);
        verify(repository).findHeaders(940001L);
        verifyNoMoreInteractions(repository);
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
        assertThat(assertOneMinorCreditorConsultation("940011").getIpAddress()).isEqualTo("192.0.2.101");
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void organisationReturnsItsNameHoldAndZeroWithoutPersonalDataLogging() throws Exception {
        var response = successfulGet(940002L);

        assertThat(response.at("/party_details/organisation").asBoolean()).isTrue();
        assertThat(response.at("/party_details/organisation_details/organisation_name").asString())
            .isEqualTo("Meridian Support Foundation");
        assertThat(response.at("/party_details").has("individual_details")).isFalse();
        assertThat(response.get("payment_hold").asBoolean()).isTrue();
        assertThat(response.get("awaiting_payout").asDecimal()).isEqualByComparingTo("0.00");
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void nullOrganisationUsesTheIndividualBranch() throws Exception {
        jdbc.update("UPDATE public.parties SET organisation=NULL WHERE party_id=940011");

        assertThat(successfulGet(940001L).at("/party_details/organisation").asBoolean()).isFalse();
        assertOneMinorCreditorConsultation("940011");
    }

    @ParameterizedTest
    @CsvSource({"940003,43.21", "940004,0.00"})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void totalsAreScopedToTheRequestedAccountIncludingNoPayments(long accountId, String expected) throws Exception {
        assertThat(successfulGet(accountId).get("awaiting_payout").asDecimal()).isEqualByComparingTo(expected);
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void returnsDistinctBigintAccountPartyAndVersionAsExactStrings() throws Exception {
        jdbc.update("""
            INSERT INTO public.parties (party_id, organisation, forenames, surname, address_line_1, country_id,
                                        account_type, restrict_personal_information)
            VALUES (9007199254742995, FALSE, 'Sarah', 'Walker', 'Example House', 940901, 'Minor Creditor', FALSE)
            """);
        jdbc.update("""
            INSERT INTO public.creditor_accounts
                (creditor_account_id, business_unit_id, account_number, creditor_account_type,
                 minor_creditor_party_id, from_suspense, hold_payout, pay_by_bacs, version_number)
            VALUES (9007199254742993, 31004, '26000998Y', 'MN', 9007199254742995, FALSE, FALSE, FALSE, 9007199254742997)
            """);
        var result = mvc.perform(get(PATH, 9007199254742993L).with(authentication(token()))
                .header("X-User-IP", "192.0.2.101"))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"9007199254742997\""))
            .andReturn();
        var response = JSON.readTree(result.getResponse().getContentAsString());
        assertThat(response.get("creditor_account_id").asString()).isEqualTo("9007199254742993");
        assertThat(response.at("/party_details/party_id").asString()).isEqualTo("9007199254742995");
        assertThat(response.get("version_number").asString()).isEqualTo("9007199254742997");
        assertOneMinorCreditorConsultation("9007199254742995");
    }

    @ParameterizedTest
    @ValueSource(longs = {949999, 940005})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void unknownAndOtherCreditorTypesReturnNotFound(long accountId) throws Exception {
        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(token()))).andReturn(), 404);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "not-a-number", "9223372036854775808"})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void rejectsMalformedNonpositiveAndOverflowIdsBeforeReading(String accountId) throws Exception {
        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(token()))).andReturn(), 400);
        verifyNoInteractions(repository, logging);
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void missingAuthenticationReturnsUnauthorizedWithoutReading() throws Exception {
        assertProblem(mvc.perform(get(PATH, 940001L)).andReturn(), 401);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "wrong-unit", "permission-elsewhere"})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void requiresPermissionInTheStoredOwningBusinessUnit(String scenario) throws Exception {
        var auth = scenario.equals("missing")
            ? DraftCasefileHttpFixture.token((short) 31004, 42L, "BUU-42", Set.of())
            : DraftCasefileHttpFixture.token((short) 31005, SEARCH_AND_VIEW_ACCOUNTS);
        long accountId = scenario.equals("permission-elsewhere") ? 940006L : 940001L;
        if (scenario.equals("permission-elsewhere")) {
            auth = token();
        }

        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(auth))).andReturn(), 403);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "unavailable"})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void featureFlagUsesOneFalseDefaultEvaluationBeforeAnyAccountAccess(String state) throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false)))
            .thenAnswer(call -> state.equals("unavailable") ? call.getArgument(2) : false);

        var result = mvc.perform(get(PATH, 940001L).with(authentication(token())))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Feature Disabled")).andReturn();
        assertProblem(result, 404);
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
        verifyNoMoreInteractions(launchDarkly);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @CsvSource({"timeout,408", "unavailable,503", "unexpected,500"})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void readFailuresReturnSafeCorrelatedProblemsWithoutConsultation(String failure, int expected) throws Exception {
        RuntimeException exception = switch (failure) {
            case "timeout" -> new QueryTimeoutException(PRIVATE);
            case "unavailable" -> new DataAccessResourceFailureException(PRIVATE);
            default -> new IllegalStateException(PRIVATE);
        };
        doThrow(exception).when(repository).findHeaders(940001L);

        assertProblem(mvc.perform(get(PATH, 940001L).with(authentication(token()))).andReturn(), expected);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-version", "missing-party", "invalid-name"})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void malformedStoredHeaderFailsWithoutLogging(String variant) throws Exception {
        switch (variant) {
            case "missing-version" -> jdbc.update(
                "UPDATE public.creditor_accounts SET version_number=NULL WHERE creditor_account_id=940001");
            case "missing-party" -> jdbc.update(
                "UPDATE public.creditor_accounts SET minor_creditor_party_id=NULL WHERE creditor_account_id=940001");
            default -> jdbc.update("UPDATE public.parties SET surname=NULL WHERE party_id=940011");
        }

        assertProblem(mvc.perform(get(PATH, 940001L).with(authentication(token()))).andReturn(), 500);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/problem+json"})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void unsupportedAcceptReturnsNotAcceptableBeforeAccountAccess(String accept) throws Exception {
        assertProblem(mvc.perform(get(PATH, 940001L).with(authentication(token())).accept(accept)).andReturn(), 406);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"7\"", "W/\"7\""})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void unchangedConditionalGetHasNoPersonalDataBodyOrConsultation(String etag) throws Exception {
        mvc.perform(get(PATH, 940001L).with(authentication(token())).header("If-None-Match", etag))
            .andExpect(status().isNotModified()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(content().string(""));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void changedConditionalGetReturnsTheBodyAndConsultation() throws Exception {
        mvc.perform(get(PATH, 940001L).with(authentication(token())).header("If-None-Match", "\"6\""))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        assertOneMinorCreditorConsultation("940011");
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void headPreservesHeaderMetadataWithoutConsultation() throws Exception {
        // MockMvc retains the generated HEAD representation; the servlet container suppresses its wire body.
        mvc.perform(head(PATH, 940001L).with(authentication(token())))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void consultationWaitsForCommitAndIsSuppressedOnRollback(boolean rollback) {
        var attributes = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            var transaction = new TransactionTemplate(transactions);
            transaction.setReadOnly(true);
            transaction.executeWithoutResult(status -> {
                service.getHeaderSummary(940001L);
                verifyNoInteractions(logging);
                if (rollback) {
                    status.setRollbackOnly();
                }
            });
            if (rollback) {
                verifyNoInteractions(logging);
            } else {
                assertOneMinorCreditorConsultation("940011");
            }
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.setRequestAttributes(attributes);
        }
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void failedHttpCompletionSuppressesTheCommittedConsultation() {
        var previous = RequestContextHolder.getRequestAttributes();
        var request = new MockHttpServletRequest("GET", "/minor-creditor-accounts/940001/header-summary");
        var response = new MockHttpServletResponse();
        var attributes = new ServletRequestAttributes(request, response);
        RequestContextHolder.setRequestAttributes(attributes);
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            service.getHeaderSummary(940001L);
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
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void transportFailurePreservesHeaderAndEmitsOnlySafeDiagnostic(boolean throwsException) throws Exception {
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
            assertThat(successfulGet(940001L).get("version_number").asString()).isEqualTo("7");
            verify(repository).findHeaders(940001L);
            verifyNoMoreInteractions(repository);
            assertOneMinorCreditorConsultation("940011");
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
                assertThat(entry.getFormattedMessage())
                    .contains("publication failed", "View Account Details - Minor Creditor", "operation_id=")
                    .doesNotContain(PRIVATE, "Sarah", "Walker", "Example House");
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
        return DraftCasefileHttpFixture.token((short) 31004, 42L, "BUU-42", Set.of(permission));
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
        assertThat(JSON.writeValueAsString(log)).doesNotContain("Sarah", "Walker", "Example House", PRIVATE);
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
        assertThat(response.getContentAsString()).doesNotContain(PRIVATE, "Sarah", "Walker", "Example House");
    }
}
