package uk.gov.hmcts.opal.controllers;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import jakarta.persistence.PersistenceException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.exception.CreditorAccountAuditException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateRequest;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateIndividual;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateOrganisation;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.CreditorAccountAuditRepository;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateDatabaseFixture;
import uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateRequests;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyShort;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateRequests.forAccount;

@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false", "management.health.redis.enabled=false", "launchdarkly.enabled=true",
    "launchdarkly.sdk-key=synthetic-test-context", "spring.jpa.open-in-view=false",
    "opal.account-details.bank-view-permission-id=987654321"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MinorCreditorAccountUpdateIntegrationTest extends BaseIntegrationTest {

    private static final String PATH = "/minor-creditor-accounts/{id}";
    private static final String FLAG = "release-1c-rm-account-details";
    private static final String BANK = "$.minor_creditor_account_party.bank_account_details";
    private static final JsonMapper JSON = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();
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
    private CreditorAccountRepository accounts;
    @MockitoSpyBean
    private CreditorAccountAuditRepository audit;
    private MinorCreditorAccountUpdateDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new MinorCreditorAccountUpdateDatabaseFixture(jdbc, transactions);
        fixture.reset();
        when(clock.instant()).thenReturn(Instant.parse("2026-12-14T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        clearInvocations(accounts, audit, launchDarkly, logging);
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void accountMaintenanceSavesTheWholeFormWithIndependentlyVisibleBanking(boolean bankView) throws Exception {
        var request = forAccount(957001);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        request.getMinorCreditorDetails().getBankAccountDetails().getUkBankDetails().get().sortCode("44-55-66");
        var action = mvc.perform(patch(PATH, 957001).with(authentication(token(bankView)))
            .header("If-Match", "\"7\"").header("X-User-IP", "192.0.2.42")
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(request)))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath("$.creditor_account_id").value("957001"))
            .andExpect(jsonPath("$.version_number").value("8"))
            .andExpect(jsonPath("$.minor_creditor_account_party.minor_creditor_party_id").value("957101"));
        if (bankView) {
            action.andExpect(jsonPath(BANK + ".uk_bank_details.sort_code").value("445566"));
        } else {
            action.andExpect(jsonPath(BANK + ".uk_bank_details").doesNotExist());
        }
        assertThat(jdbc.queryForList("SELECT field_code FROM public.amendments WHERE associated_record_id='957001' "
            + "ORDER BY field_code", Short.class)).containsExactly((short) 6, (short) 44);
        assertThat(jdbc.queryForObject("SELECT a.last_changed_date=p.last_changed_date "
            + "AND a.last_changed_date=TIMESTAMP '2026-12-14 12:00:00' FROM creditor_accounts a "
            + "JOIN parties p ON p.party_id=a.minor_creditor_party_id WHERE a.creditor_account_id=957001",
            Boolean.class)).isTrue();
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void unchangedSaveKeepsTheExistingEtagAndDoesNotPublish() throws Exception {
        mvc.perform(patch(PATH, 957001).with(authentication(token(false))).header("If-Match", "\"7\"")
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(forAccount(957001))))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        assertNoMutation();
        verifyNoInteractions(audit);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-title", "empty-title", "missing-line", "null-country", "wrong-party",
        "overflow-party", "readonly", "both-names", "null-bank", "unknown-country", "missing-bank", "nul-text"})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void rejectsInvalidCompleteFormsWithoutMutation(String scenario) throws Exception {
        ObjectNode body = JSON.valueToTree(forAccount(957001));
        var details = (ObjectNode) body.get("minor_creditor_details");
        var individual = (ObjectNode) details.at("/party_details/individual_details");
        var address = (ObjectNode) details.get("address_details");
        switch (scenario) {
            case "missing-title" -> individual.remove("title");
            case "empty-title" -> individual.put("title", "");
            case "missing-line" -> address.remove("address_line_2");
            case "null-country" -> address.putNull("country_id");
            case "wrong-party" -> details.put("party_id", "957102");
            case "overflow-party" -> details.put("party_id", "9223372036854775808");
            case "readonly" -> details.put("pay_by_bacs", true);
            case "both-names" -> ((ObjectNode) details.get("party_details"))
                .putObject("organisation_details").put("organisation_name", "Willow Support Trust");
            case "null-bank" -> details.putNull("bank_account_details");
            case "unknown-country" -> address.put("country_id", "957099");
            case "missing-bank" -> details.remove("bank_account_details");
            case "nul-text" -> address.put("address_line_2", "Apartment\u0000 4");
            default -> throw new IllegalArgumentException(scenario);
        }
        assertProblem(mvc.perform(patch(PATH, 957001).with(authentication(token(true)))
            .header("If-Match", "\"7\"").contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsBytes(body))).andReturn(), 400);
        assertNoMutation();
        verifyNoInteractions(audit);
    }

    @ParameterizedTest
    @CsvSource({"957001,non-uk,false", "957001,none,false", "957002,uk,true", "957002,none,false",
        "957003,uk,true", "957003,non-uk,false"})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void savesEveryBankTransitionWithoutRequiringBankViewing(long id, String type, boolean bacs) throws Exception {
        var request = forAccount(id);
        request.getMinorCreditorDetails().setBankAccountDetails(switch (type) {
            case "uk" -> MinorCreditorAccountUpdateRequests.ukBank();
            case "non-uk" -> MinorCreditorAccountUpdateRequests.nonUkBank();
            default -> MinorCreditorAccountUpdateRequests.noBank();
        });
        mvc.perform(patch(PATH, id).with(authentication(token(false))).header("If-Match", "\"7\"")
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(request)))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath(BANK + ".uk_bank_details").doesNotExist())
            .andExpect(jsonPath(BANK + ".non_uk_bank_details").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT pay_by_bacs FROM public.creditor_accounts WHERE creditor_account_id=?",
            Boolean.class, id)).isEqualTo(bacs);
    }

    @ParameterizedTest
    @ValueSource(strings = {"no-maintenance", "wrong-bu", "bank-only"})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void deniesMissingOrWrongBusinessUnitWritePermission(String scenario) throws Exception {
        var auth = switch (scenario) {
            case "no-maintenance" -> DraftCasefileHttpFixture.token((short) 31971, SEARCH_AND_VIEW_ACCOUNTS);
            case "wrong-bu" -> DraftCasefileHttpFixture.token((short) 31972, ACCOUNT_MAINTENANCE);
            default -> DraftCasefileHttpFixture.token((short) 31971, 123L, "caseworker-792",
                Set.of(new Permission(987654321L, "RM View Creditor Bank Details")));
        };
        assertProblem(mvc.perform(patch(PATH, 957001).with(authentication(auth)).header("If-Match", "\"7\"")
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(forAccount(957001))))
            .andReturn(), 403);
        assertNoMutation();
    }

    @ParameterizedTest
    @ValueSource(strings = {"off", "unavailable"})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void disabledFeatureUsesFalseFallbackBeforeAnyBusinessRead(String mode) throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false)))
            .thenAnswer(invocation -> mode.equals("off") ? false : invocation.getArgument(2));
        assertProblem(perform(957001, "\"7\"", forAccount(957001)), 404);
        verify(accounts, never()).findMinorCreditorById(anyLong());
        verifyNoInteractions(audit, logging);
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void staleUnchangedFormReturnsConflict() throws Exception {
        assertProblem(perform(957001, "\"6\"", forAccount(957001)), 409);
        assertNoMutation();
    }

    @ParameterizedTest
    @ValueSource(ints = {408, 500, 503})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void mapsFailureCategoriesToProblemJsonWithoutSaving(int expected) throws Exception {
        RuntimeException failure = switch (expected) {
            case 408 -> new QueryTimeoutException("Creditor account audit timed out");
            case 503 -> new DataAccessResourceFailureException("Creditor account audit unavailable");
            default -> new CreditorAccountAuditException("Creditor account audit failed");
        };
        doThrow(failure).when(audit).initialise(anyLong());
        var request = forAccount(957001);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        assertProblem(perform(957001, "\"7\"", request), expected);
        assertNoMutation();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void publisherFailureAfterCommitPreservesSuccessWithoutReplaying(boolean throwsException) throws Exception {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(invocation -> {
            if (throwsException) {
                throw new IllegalStateException("SYNTHETIC_PRIVATE_TRANSPORT_PAYLOAD");
            }
            return false;
        });
        var request = forAccount(957001);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        assertThat(perform(957001, "\"7\"", request).getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForObject("SELECT version_number FROM public.creditor_accounts "
            + "WHERE creditor_account_id=957001", Long.class)).isEqualTo(8);
        verify(audit, times(1)).initialise(957001L);
        verify(logging, times(1)).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void persistenceDiagnosticsExcludePrivateValuesFromProblemAndApplicationLogs() throws Exception {
        doThrow(new JpaSystemException(new PersistenceException("SYNTHETIC_PRIVATE_NAME_BANK",
            new SQLException("SYNTHETIC_PRIVATE_NAME_BANK", "XX000"))))
            .when(audit).finalise(anyLong(), anyShort(), anyString());
        var logger = (Logger) LoggerFactory.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            var request = forAccount(957001);
            request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
            var result = perform(957001, "\"7\"", request);
            assertProblem(result, 500);
            assertThat(result.getResponse().getContentAsString()).doesNotContain("SYNTHETIC_PRIVATE_NAME_BANK");
            assertThat(appender.list).allSatisfy(entry -> {
                assertThat(entry.getFormattedMessage()).doesNotContain("SYNTHETIC_PRIVATE_NAME_BANK");
                if (entry.getThrowableProxy() != null) {
                    assertThat(ch.qos.logback.classic.spi.ThrowableProxyUtil.asString(entry.getThrowableProxy()))
                        .doesNotContain("SYNTHETIC_PRIVATE_NAME_BANK");
                }
            });
            assertNoMutation();
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void withheldBankingCanBeOmittedWhileAnExplicitNullClearsAnOptionalAddress() throws Exception {
        ObjectNode body = JSON.valueToTree(forAccount(957001));
        var details = (ObjectNode) body.get("minor_creditor_details");
        details.remove("bank_account_details");
        ((ObjectNode) details.get("address_details")).putNull("address_line_3");
        mvc.perform(patch(PATH, 957001).with(authentication(token(false))).header("If-Match", "\"7\"")
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(body)))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"8\""));
        assertThat(jdbc.queryForObject("SELECT address_line_3 FROM parties WHERE party_id=957101", String.class))
            .isNull();
        assertThat(jdbc.queryForMap("SELECT bank_sort_code,pay_by_bacs FROM creditor_accounts "
            + "WHERE creditor_account_id=957001")).containsEntry("bank_sort_code", "112233")
            .containsEntry("pay_by_bacs", true);
    }

    @ParameterizedTest
    @ValueSource(longs = {957001, 957002, 957004, 957005})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void onlyOrdinaryMinorCreditorsCanConvertTheirNameBranch(long id) throws Exception {
        var request = forAccount(id);
        var names = request.getMinorCreditorDetails().getPartyDetails();
        boolean toOrganisation = !names.isOrganisation();
        names.setOrganisation(toOrganisation);
        names.individualDetails(toOrganisation ? null : new MinorCreditorAccountUpdateIndividual()
            .title("Mr").forenames("James").surname("Wilson"));
        names.organisationDetails(toOrganisation ? new MinorCreditorAccountUpdateOrganisation()
            .organisationName("Willow Family Support") : null);
        var result = perform(id, "\"7\"", request);
        if (id == 957004 || id == 957005) {
            assertProblem(result, 400);
            assertThat(jdbc.queryForObject("SELECT version_number FROM creditor_accounts WHERE creditor_account_id=?",
                Long.class, id)).isEqualTo(7);
            verifyNoInteractions(logging, audit);
        } else {
            assertThat(result.getResponse().getStatus()).isEqualTo(200);
            var saved = jdbc.queryForMap("SELECT organisation,forenames,organisation_name FROM parties "
                + "WHERE party_id=?", id + 100);
            assertThat(saved).containsEntry("organisation", toOrganisation)
                .containsEntry("forenames", toOrganisation ? null : "James")
                .containsEntry("organisation_name", toOrganisation ? "Willow Family Support" : null);
            verify(logging).personalDataAccessLogAsync(any());
        }
    }

    @ParameterizedTest
    @ValueSource(longs = {957004, 957005})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void sameTypeApplicantEditsPreserveFieldsOutsideTheMinorCreditorForm(long id) throws Exception {
        var before = jdbc.queryForMap("SELECT birth_date,email_1,foreign_authority_reference,"
            + "restrict_personal_information FROM parties WHERE party_id=?", id + 100);
        var request = forAccount(id);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        assertThat(perform(id, "\"7\"", request).getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbc.queryForMap("SELECT birth_date,email_1,foreign_authority_reference,"
            + "restrict_personal_information FROM parties WHERE party_id=?", id + 100)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aliases WHERE alias_id=957431", Long.class)).isEqualTo(1);
        if (id == 957005) {
            verifyNoInteractions(logging);
        } else {
            verify(logging).personalDataAccessLogAsync(any());
        }
    }

    @ParameterizedTest
    @CsvSource({"missing-header,400", "weak-header,400", "overflow-header,400", "malformed,400",
        "zero-path,400", "overflow-path,400", "unknown,404", "confiscation,404", "major,404",
        "unauthenticated,401", "accept,406", "media,415"})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void commonHttpFailuresNeverChangeTheAccount(String scenario, int expected) throws Exception {
        String id = switch (scenario) {
            case "zero-path" -> "0";
            case "overflow-path" -> "9223372036854775808";
            case "unknown" -> "957099";
            case "confiscation" -> "957007";
            case "major" -> "957008";
            default -> "957001";
        };
        var request = patch(PATH, id).contentType(MediaType.APPLICATION_JSON)
            .content(JSON.writeValueAsBytes(forAccount(957001)));
        if (!scenario.equals("unauthenticated")) {
            request.with(authentication(token(false)));
        }
        if (!scenario.equals("missing-header")) {
            request.header("If-Match", switch (scenario) {
                case "weak-header" -> "W/\"7\"";
                case "overflow-header" -> "\"9223372036854775808\"";
                default -> "\"7\"";
            });
        }
        if (scenario.equals("malformed")) {
            request.content("{invalid");
        } else if (scenario.equals("accept")) {
            request.accept(MediaType.APPLICATION_XML);
        } else if (scenario.equals("media")) {
            request.contentType(MediaType.TEXT_PLAIN);
        }
        var result = mvc.perform(request).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(expected);
        if (expected != 401) {
            assertProblem(result, expected);
        }
        assertNoMutation();
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void largeIdentifiersAndVersionsKeepTheirExactDecimalValue() throws Exception {
        var request = forAccount(9007199254751993L);
        request.getMinorCreditorDetails().getAddressDetails().addressLine2("Apartment 4");
        var result = perform(9007199254751993L, "\"9007199254751997\"", request);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        var body = JSON.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("creditor_account_id").asString()).isEqualTo("9007199254751993");
        assertThat(body.get("version_number").asString()).isEqualTo("9007199254751998");
        assertThat(result.getResponse().getHeader("ETag")).isEqualTo("\"9007199254751998\"");
    }

    private MvcResult perform(long id, String version, MinorCreditorAccountUpdateRequest request) throws Exception {
        return mvc.perform(patch(PATH, id).with(authentication(token(false))).header("If-Match", version)
            .contentType(MediaType.APPLICATION_JSON).content(JSON.writeValueAsBytes(request))).andReturn();
    }

    private static OpalJwtAuthenticationToken token(boolean bankView) {
        var write = new Permission(ACCOUNT_MAINTENANCE.getId(), ACCOUNT_MAINTENANCE.getDescription());
        return DraftCasefileHttpFixture.token((short) 31971, 123L, "caseworker-792", bankView
            ? Set.of(write, new Permission(987654321L, "RM View Creditor Bank Details")) : Set.of(write));
    }

    private void assertNoMutation() {
        assertThat(jdbc.queryForObject("SELECT version_number FROM public.creditor_accounts "
            + "WHERE creditor_account_id=957001", Long.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.amendments WHERE associated_record_id='957001'",
            Long.class)).isZero();
        verifyNoInteractions(logging);
    }

    private static void assertProblem(MvcResult result, int expected) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(expected);
        assertThat(result.getResponse().getContentType()).startsWith("application/problem+json");
        assertThat(JSON.readTree(result.getResponse().getContentAsString()).get("status").asInt()).isEqualTo(expected);
        assertThat(result.getResponse().getHeader("ETag")).isNull();
    }
}
