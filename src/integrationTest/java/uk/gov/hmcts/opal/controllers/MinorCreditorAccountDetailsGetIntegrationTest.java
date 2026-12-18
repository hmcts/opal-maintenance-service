package uk.gov.hmcts.opal.controllers;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import uk.gov.hmcts.opal.support.MinorCreditorAccountDetailsDatabaseFixture;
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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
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
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsRepository;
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
    "spring.jpa.open-in-view=false",
    "opal.account-details.bank-view-permission-id=987654321"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MinorCreditorAccountDetailsGetIntegrationTest extends BaseIntegrationTest {

    private static final String PATH = "/minor-creditor-accounts/{id}";
    private static final String FLAG = "release-1c-rm-account-details";
    private static final String PRIVATE = "SYNTHETIC_PRIVATE_NAME_BANK_NOTE_TOKEN_RAW_ERROR";
    private static final Instant NOW = Instant.parse("2026-12-11T12:00:00Z");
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
    private MinorCreditorAccountDetailsRepository repository;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;

    private MinorCreditorAccountDetailsDatabaseFixture fixture;

    @BeforeEach
    void enableFeatureAndTransport() {
        fixture = new MinorCreditorAccountDetailsDatabaseFixture(jdbc, transactions);
        fixture.create();
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        clearInvocations(repository, launchDarkly, logging);
    }


    @AfterEach
    void removeOwnedRows() {
        fixture.cleanup();
    }

    @ParameterizedTest
    @CsvSource({"956001,true", "956001,false", "956002,true", "956002,false", "956003,true", "956003,false",
        "956004,true", "956004,false", "956007,true", "956010,true"})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void returnsCompleteDetailsWithIndependentlyAuthorisedBanking(long id, boolean bankPermission) throws Exception {
        var before = jdbc.queryForMap("SELECT * FROM public.creditor_accounts WHERE creditor_account_id=?", id);
        var partyBefore = jdbc.queryForMap("SELECT * FROM public.parties WHERE party_id=?", id + 10);
        var auth = bankPermission ? token() : DraftCasefileHttpFixture.token((short) 31961, SEARCH_AND_VIEW_ACCOUNTS);
        var result = mvc.perform(get(PATH, id).with(authentication(auth)).header("X-User-IP", "192.0.2.101"))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\"")).andReturn();

        assertThat(JSON.readTree(result.getResponse().getContentAsString()))
            .isEqualTo(expectedBody(id, bankPermission));
        assertThat(jdbc.queryForMap("SELECT * FROM public.creditor_accounts WHERE creditor_account_id=?", id))
            .isEqualTo(before);
        assertThat(jdbc.queryForMap("SELECT * FROM public.parties WHERE party_id=?", id + 10)).isEqualTo(partyBefore);
        verify(repository).findDetails(id);
        verifyNoMoreInteractions(repository);
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
        if (id == 956002) {
            // Organisation-only creditor details do not create an individual Consultation.
            verifyNoInteractions(logging);
        } else {
            assertThat(assertOneMinorCreditorConsultation(Long.toString(id + 10)).getIpAddress())
                .isEqualTo("192.0.2.101");
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {956008, 956009})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void invalidVisibleBankingFailsButWithheldBankingStillReturnsTheType(long id) throws Exception {
        assertProblem(mvc.perform(get(PATH, id).with(authentication(token()))).andReturn(), 500);
        verifyNoInteractions(logging);
        var withoutBank = DraftCasefileHttpFixture.token((short) 31961, SEARCH_AND_VIEW_ACCOUNTS);
        mvc.perform(get(PATH, id).with(authentication(withoutBank)))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.minor_creditor_account_party.bank_account_details.bank_account_type")
                .value(id == 956008 ? "UK Bank" : "Non-UK Bank"))
            .andExpect(jsonPath("$.minor_creditor_account_party.bank_account_details.uk_bank_details").doesNotExist())
            .andExpect(jsonPath("$.minor_creditor_account_party.bank_account_details.non_uk_bank_details")
                .doesNotExist());
        assertOneMinorCreditorConsultation(Long.toString(id + 10));
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void minimalNonUkBankingReturnsOnlyRequiredFieldsWhenAuthorised() throws Exception {
        jdbc.update("""
            UPDATE public.creditor_accounts SET non_uk_bank_detail=
            '{"account_name":"Rachel Collins","payment_reference":"MAINTENANCE"}'::json
            WHERE creditor_account_id=956003
            """);
        var body = successfulGet(956003L);
        var bank = body.at("/minor_creditor_account_party/bank_account_details");
        assertThat(bank.get("non_uk_bank_details")).isEqualTo(JSON.readTree("""
            {"account_name":"Rachel Collins","payment_reference":"MAINTENANCE"}
            """));
        assertOneMinorCreditorConsultation("956013");
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void bankPermissionAloneCannotReadTheAccount() throws Exception {
        var onlyBank = DraftCasefileHttpFixture.token((short) 31961, 123L, "BUU-1",
            Set.of(new Permission(987654321L, "Synthetic bank-view permission")));
        assertProblem(mvc.perform(get(PATH, 956001L).with(authentication(onlyBank))).andReturn(), 403);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void preservesBigintIdentityAndVersionAtTheHttpBoundary() throws Exception {
        var result = mvc.perform(get(PATH, 9007199254750993L).with(authentication(token())))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"9007199254750997\"")).andReturn();
        var body = JSON.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("creditor_account_id").asString()).isEqualTo("9007199254750993");
        assertThat(body.at("/minor_creditor_account_party/minor_creditor_party_id").asString())
            .isEqualTo("9007199254750995");
        assertThat(body.get("version_number").asString()).isEqualTo("9007199254750997");
        assertOneMinorCreditorConsultation("9007199254750995");
    }

    private static JsonNode expectedBody(long id, boolean bankPermission) {
        var body = (tools.jackson.databind.node.ObjectNode) JSON.readTree("""
            {"creditor_account_id":"956001","version_number":"7","minor_creditor_account_party":{
             "minor_creditor_party_id":"956011","minor_creditor_party_type":"Minor creditor",
             "party_details":{"organisation":false,
               "individual_details":{"title":"Ms","forenames":"Helen","surname":"Carter"}},
             "address_details":{"address_line_1":"12 Orchard Way","address_line_2":"Cambridge",
               "postcode":"CB2 1AB","country_id":"956901","country_name":"United Kingdom"},
             "bank_account_details":{"bank_account_type":"UK Bank","uk_bank_details":{
               "account_name":"Helen Carter","sort_code":"112233","account_number":"12345678",
               "payment_reference":"MAINTENANCE"}}}}
            """);
        body.put("creditor_account_id", Long.toString(id));
        var party = (tools.jackson.databind.node.ObjectNode) body.get("minor_creditor_account_party");
        party.put("minor_creditor_party_id", Long.toString(id + 10));
        var details = (tools.jackson.databind.node.ObjectNode) party.get("party_details");
        if (id == 956002) {
            details.put("organisation", true).remove("individual_details");
            details.putObject("organisation_details").put("organisation_name", "Meridian Support Foundation");
        } else {
            var name = (tools.jackson.databind.node.ObjectNode) details.get("individual_details");
            if (id == 956003) {
                name.put("forenames", "Rachel").put("surname", "Collins");
            } else if (id == 956004) {
                name.put("title", "Mr").put("forenames", "Samuel").put("surname", "Bennett");
            } else if (id == 956007) {
                name.put("title", "Mr").put("forenames", "Oliver").put("surname", "Hughes");
            } else if (id == 956010) {
                name.put("forenames", "Alice").put("surname", "Turner");
            }
        }
        if (id == 956002 || id == 956003) {
            var address = (tools.jackson.databind.node.ObjectNode) party.get("address_details");
            address.put("address_line_1", "24 rue des Lilas").put("address_line_2", "Lyon").put("postcode", "69003")
                .put("country_id", "956902").put("country_name", "France");
        }
        var bank = (tools.jackson.databind.node.ObjectNode) party.get("bank_account_details");
        if (id == 956003) {
            bank.put("bank_account_type", "Non-UK Bank").remove("uk_bank_details");
            bank.set("non_uk_bank_details", JSON.readTree("""
                {"account_name":"Rachel Collins","payment_reference":"MAINTENANCE","bic_or_swift_code":"BNPAFRPP",
                 "iban":"FR123456789","bank_name":"Banque du Rhone","branch_code_or_sort_code":"1234",
                 "account_number":"987654321"}
                """));
        } else if (id == 956004) {
            bank.put("bank_account_type", "None or not applicable").remove("uk_bank_details");
        }
        if (!bankPermission) {
            bank.remove("uk_bank_details");
            bank.remove("non_uk_bank_details");
        }
        return body;
    }

    @ParameterizedTest
    @ValueSource(longs = {956999, 956005})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void unknownAndOtherCreditorTypesReturnNotFound(long accountId) throws Exception {
        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(token()))).andReturn(), 404);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "not-a-number", "9223372036854775808"})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void rejectsMalformedNonpositiveAndOverflowIdsBeforeReading(String accountId) throws Exception {
        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(token()))).andReturn(), 400);
        verifyNoInteractions(repository, logging);
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void missingAuthenticationReturnsUnauthorizedWithoutReading() throws Exception {
        assertProblem(mvc.perform(get(PATH, 956001L)).andReturn(), 401);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "wrong-unit", "permission-elsewhere"})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void requiresPermissionInTheStoredOwningBusinessUnit(String scenario) throws Exception {
        var auth = scenario.equals("missing")
            ? DraftCasefileHttpFixture.token((short) 31961, 123L, "BUU-1", Set.of())
            : DraftCasefileHttpFixture.token((short) 31962, SEARCH_AND_VIEW_ACCOUNTS);
        long accountId = scenario.equals("permission-elsewhere") ? 956006L : 956001L;
        if (scenario.equals("permission-elsewhere")) {
            auth = token();
        }

        assertProblem(mvc.perform(get(PATH, accountId).with(authentication(auth))).andReturn(), 403);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "unavailable"})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void featureFlagUsesOneFalseDefaultEvaluationBeforeAnyAccountAccess(String state) throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false)))
            .thenAnswer(call -> state.equals("unavailable") ? call.getArgument(2) : false);

        var result = mvc.perform(get(PATH, 956001L).with(authentication(token())))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Feature Disabled")).andReturn();
        assertProblem(result, 404);
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
        verifyNoMoreInteractions(launchDarkly);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @CsvSource({"timeout,408", "unavailable,503", "unexpected,500"})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void readFailuresReturnSafeCorrelatedProblemsWithoutConsultation(String failure, int expected) throws Exception {
        RuntimeException exception = switch (failure) {
            case "timeout" -> new QueryTimeoutException(PRIVATE);
            case "unavailable" -> new DataAccessResourceFailureException(PRIVATE);
            default -> new IllegalStateException(PRIVATE);
        };
        doThrow(exception).when(repository).findDetails(956001L);

        assertProblem(mvc.perform(get(PATH, 956001L).with(authentication(token()))).andReturn(), expected);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-version", "missing-party", "invalid-name"})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void malformedStoredSummaryFailsWithoutLogging(String variant) throws Exception {
        switch (variant) {
            case "missing-version" -> jdbc.update(
                "UPDATE public.creditor_accounts SET version_number=NULL WHERE creditor_account_id=956001");
            case "missing-party" -> jdbc.update(
                "UPDATE public.creditor_accounts SET minor_creditor_party_id=NULL WHERE creditor_account_id=956001");
            default -> jdbc.update("UPDATE public.parties SET surname=NULL WHERE party_id=956011");
        }

        assertProblem(mvc.perform(get(PATH, 956001L).with(authentication(token()))).andReturn(), 500);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/problem+json"})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void unsupportedAcceptReturnsNotAcceptableBeforeAccountAccess(String accept) throws Exception {
        assertProblem(mvc.perform(get(PATH, 956001L).with(authentication(token())).accept(accept)).andReturn(), 406);
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"7\"", "W/\"7\""})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void unchangedConditionalGetHasNoPersonalDataBodyOrConsultation(String etag) throws Exception {
        mvc.perform(get(PATH, 956003L).with(authentication(token())).header("If-None-Match", etag))
            .andExpect(status().isNotModified()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(content().string(""));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void changedConditionalGetReturnsTheBodyAndConsultation() throws Exception {
        mvc.perform(get(PATH, 956003L).with(authentication(token())).header("If-None-Match", "\"6\""))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        assertOneMinorCreditorConsultation("956013");
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void headPreservesMetadataWithoutConsultation() throws Exception {
        // MockMvc retains the generated HEAD representation; the servlet container suppresses its wire body.
        mvc.perform(head(PATH, 956003L).with(authentication(token())))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void consultationWaitsForCommitAndIsSuppressedOnRollback(boolean rollback) {
        var attributes = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            var transaction = new TransactionTemplate(transactions);
            transaction.setReadOnly(true);
            transaction.executeWithoutResult(status -> {
                service.getDetails(956003L);
                verifyNoInteractions(logging);
                if (rollback) {
                    status.setRollbackOnly();
                }
            });
            if (rollback) {
                verifyNoInteractions(logging);
            } else {
                assertOneMinorCreditorConsultation("956013");
            }
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.setRequestAttributes(attributes);
        }
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void failedHttpCompletionSuppressesTheCommittedConsultation() {
        var previous = RequestContextHolder.getRequestAttributes();
        var request = new MockHttpServletRequest("GET", "/minor-creditor-accounts/956003");
        var response = new MockHttpServletResponse();
        var attributes = new ServletRequestAttributes(request, response);
        RequestContextHolder.setRequestAttributes(attributes);
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            service.getDetails(956003L);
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
    @JiraStory("PO-11791")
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
            assertThat(successfulGet(956003L).get("version_number").asString()).isEqualTo("7");
            verify(repository).findDetails(956003L);
            verifyNoMoreInteractions(repository);
            assertOneMinorCreditorConsultation("956013");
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
        return DraftCasefileHttpFixture.token((short) 31961, 123L, "BUU-1",
            Set.of(permission, new Permission(987654321L, "Synthetic bank-view permission")));
    }

    private PersonalDataProcessingLogDetails assertOneMinorCreditorConsultation(String partyId) {
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(capture.capture());
        verifyNoMoreInteractions(logging);
        var log = capture.getValue();
        assertThat(log.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
        assertThat(log.getBusinessIdentifier()).isEqualTo("View Account Details - Minor Creditor");
        assertThat(log.getCreatedAt()).isEqualTo(NOW.atOffset(ZoneOffset.UTC));
        assertThat(log.getCreatedBy().getIdentifier()).isEqualTo("123");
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
