package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.RespondentAccountAuditRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementDatabaseFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementRequests.json;

@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true", "launchdarkly.sdk-key=test-party-put",
    "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RespondentAccountPartyPutIntegrationTest extends BaseIntegrationTest {
    private static final String PATH = "/respondent-accounts/{account}/respondent-account-party";
    private static final String FLAG = "release-1c-rm-account-details";
    private static final String PRIVATE = "PRIVATE_NI_EMAIL_ADDRESS_BANKING_AMENDMENT_SENTINEL";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private DataSource dataSource;
    @MockitoSpyBean
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoSpyBean
    private RespondentAccountWriteRepository accounts;
    @MockitoSpyBean
    private RespondentAccountAuditRepository audit;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;

    @BeforeEach
    void prepare() {
        new RespondentAccountPartyReplacementDatabaseFixture(dataSource, jdbc, transactions).reset();
        when(clock.instant()).thenReturn(Instant.parse("2026-11-30T12:00:00Z"));
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @AfterEach
    void removeFailureFixture() {
        jdbc.execute("DROP TRIGGER IF EXISTS p11786_private_failure ON public.amendments");
        jdbc.execute("DROP FUNCTION IF EXISTS public.p11786_private_failure()");
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void noOpStillReturns200WhenIfNoneMatchEqualsTheCurrentVersion() throws Exception {
        mvc.perform(putRequest().header("If-None-Match", "\"7\"").content(json().toString()))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.version_number").value("7"));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void preservesAccountRelationshipAndPartyIdsAboveJavascriptIntegerPrecision() throws Exception {
        jdbc.update("""
            INSERT INTO parties (party_id,organisation,forenames,surname,address_line_1,country_id,
                restrict_personal_information,account_type)
            VALUES (9007199254741997,false,'Daniel James','Turner','34 Willow Road',930021,false,'Respondent')
            """);
        jdbc.update("DELETE FROM respondent_account_parties WHERE respondent_account_party_id=930101");
        jdbc.update("""
            UPDATE respondent_accounts SET respondent_account_id=9007199254741993
            WHERE respondent_account_id=930001
            """);
        jdbc.update("""
            INSERT INTO respondent_account_parties
                (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
            VALUES (9007199254741995,9007199254741993,9007199254741997,'Respondent')
            """);
        var body = json();
        var party = (ObjectNode) body.get("respondent_account_party");
        party.put("party_id", "9007199254741997");
        ((ObjectNode) party.get("individual_details")).putArray("aliases");
        mvc.perform(put(PATH, 9007199254741993L).with(authentication(
            DraftCasefileHttpFixture.token((short) 31003, ACCOUNT_MAINTENANCE)))
            .contentType(MediaType.APPLICATION_JSON).header("If-Match", "\"7\"").content(body.toString()))
            .andExpect(status().isOk()).andExpect(jsonPath("$.respondent_account_id").value("9007199254741993"))
            .andExpect(jsonPath("$.respondent_account_party.respondent_account_party_id").value("9007199254741995"))
            .andExpect(jsonPath("$.respondent_account_party.party_id").value("9007199254741997"));
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void procedureDiagnosticsAreAbsentFromTheResponseAndApplicationLogs(CapturedOutput output) throws Exception {
        jdbc.execute("""
            CREATE FUNCTION public.p11786_private_failure() RETURNS trigger LANGUAGE plpgsql AS $$
            BEGIN RAISE EXCEPTION 'PRIVATE_NI_EMAIL_ADDRESS_BANKING_AMENDMENT_SENTINEL'; END; $$;
            CREATE TRIGGER p11786_private_failure BEFORE INSERT ON public.amendments
            FOR EACH ROW EXECUTE FUNCTION public.p11786_private_failure();
            """);
        var body = json();
        ((ObjectNode) body.at("/respondent_account_party/individual_details")).put("surname", "Wilson");
        var before = state();
        var response = mvc.perform(putRequest().content(body.toString()))
            .andExpect(status().isInternalServerError()).andExpect(header().doesNotExist("ETag"))
            .andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain(PRIVATE, "daniel.turner", "AB123456C");
        assertThat(output.getAll()).doesNotContain(PRIVATE);
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void publicationFailureStillReturnsTheCommittedSuccess(boolean exception) throws Exception {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(call -> {
            if (exception) {
                throw new IllegalStateException(PRIVATE);
            }
            return false;
        });
        var body = json();
        ((ObjectNode) body.at("/respondent_account_party/individual_details")).put("surname", "Wilson");
        mvc.perform(putRequest().content(body.toString())).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"8\""));
        assertThat(version()).isEqualTo(8);
        assertThat(jdbc.queryForObject("SELECT surname FROM parties WHERE party_id=930011", String.class))
            .isEqualTo("Wilson");
        verify(logging).personalDataAccessLogAsync(any());
        verify(audit, times(1)).initialise(930001L);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void savesAndReturnsACompleteFreshResponseWithTheGoverningEtag() throws Exception {
        var body = json();
        ((ObjectNode) body.at("/respondent_account_party/individual_details")).put("surname", "Wilson");
        mvc.perform(putRequest().content(body.toString())).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath("$.version_number").value("8"))
            .andExpect(jsonPath("$.respondent_account_party.party_id").value("930011"))
            .andExpect(jsonPath("$.respondent_account_party.respondent_account_party_id").value("930101"))
            .andExpect(jsonPath("$.respondent_account_party.individual_details.surname").value("Wilson"))
            .andExpect(jsonPath("$.respondent_account_party.individual_details.age").value("40"));
        mvc.perform(get(PATH, 930001, 930101).with(authentication(
            DraftCasefileHttpFixture.token((short) 31003, SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isOk()).andExpect(jsonPath("$.respondent_account_party.individual_details.surname")
                .value("Wilson"));
    }

    @ParameterizedTest
    @MethodSource("requiredPaths")
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void omissionOfAnyWritableMemberIsRejectedBeforeMutation(String path) throws Exception {
        var body = json();
        int separator = path.lastIndexOf('/');
        ((ObjectNode) body.at(path.substring(0, separator))).remove(path.substring(separator + 1));
        var before = state();
        mvc.perform(putRequest().content(body.toString())).andExpect(status().isBadRequest())
            .andExpect(header().doesNotExist("ETag"));
        assertThat(state()).isEqualTo(before);
        verify(audit, never()).initialise(930001L);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void explicitNullsAndEmptyAliasesClearTheSavedValues() throws Exception {
        var body = json();
        var party = (ObjectNode) body.get("respondent_account_party");
        party.putNull("contact_details").putNull("employment_details").putNull("third_party_details");
        var individual = (ObjectNode) party.get("individual_details");
        individual.putNull("title").putNull("date_of_birth").putNull("national_insurance_number");
        individual.set("aliases", tools.jackson.databind.json.JsonMapper.builder().build().createArrayNode());
        mvc.perform(putRequest().content(body.toString())).andExpect(status().isOk())
            .andExpect(jsonPath("$.third_party_contact_id").doesNotExist())
            .andExpect(jsonPath("$.debtor_detail_id").value("930301"))
            .andExpect(jsonPath("$.respondent_account_party.contact_details").doesNotExist())
            .andExpect(jsonPath("$.respondent_account_party.individual_details.aliases").isEmpty());
        assertThat(jdbc.queryForObject("SELECT count(*) FROM aliases WHERE party_id=930011", Integer.class)).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "7", "W/\"7\"", "\"7\",\"8\"", "\"9223372036854775808\""})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void malformedOrMissingPreconditionsAreBadRequests(String value) throws Exception {
        var request = putRequest().content(json().toString());
        request.headers(headers -> headers.remove("If-Match"));
        if (!value.equals("missing")) {
            request.header("If-Match", value);
        }
        mvc.perform(request).andExpect(status().isBadRequest());
        assertThat(version()).isEqualTo(7);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"age", "country_name", "last_changed_date", "unexpected"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void serverOwnedOrUnknownMembersAreRejected(String key) throws Exception {
        var body = json();
        ((ObjectNode) body.at("/respondent_account_party/individual_details")).put(key, PRIVATE);
        mvc.perform(putRequest().content(body.toString())).andExpect(status().isBadRequest());
        assertThat(version()).isEqualTo(7);
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "wrong-role"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void missingRespondentAssociationIsNotFound(String scenario) throws Exception {
        if (scenario.equals("missing")) {
            jdbc.update("DELETE FROM respondent_account_parties WHERE respondent_account_party_id=930101");
        } else {
            jdbc.update("UPDATE respondent_account_parties SET association_type='Applicant' "
                + "WHERE respondent_account_party_id=930101");
        }
        mvc.perform(putRequest().content(json().toString())).andExpect(status().isNotFound());
        assertThat(version()).isEqualTo(7);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void retiredCompoundPutRouteCannotChangeTheAccount() throws Exception {
        mvc.perform(put("/respondent-accounts/{account}/respondent-account-parties/{relationship}", 930001, 930101)
            .with(authentication(DraftCasefileHttpFixture.token((short) 31003, ACCOUNT_MAINTENANCE)))
            .contentType(MediaType.APPLICATION_JSON).header("If-Match", "\"7\"").content(json().toString()))
            .andExpect(status().isNotFound());
        assertThat(version()).isEqualTo(7);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"stale", "party-id", "shared-party", "shared-debtor", "shared-third"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void staleIdentityOrSharedChangesConflict(String scenario) throws Exception {
        var body = json();
        var party = (ObjectNode) body.get("respondent_account_party");
        switch (scenario) {
            case "party-id" -> party.put("party_id", "930012");
            case "shared-party" -> {
                jdbc.update("""
                    UPDATE respondent_account_parties SET associated_account_id=930011
                    WHERE respondent_account_party_id=930102
                    """);
                ((ObjectNode) party.get("individual_details")).put("surname", "Wilson");
            }
            case "shared-debtor" -> {
                jdbc.update("""
                    UPDATE respondent_accounts SET debtor_detail_id=930301
                    WHERE respondent_account_id=930002
                    """);
                ((ObjectNode) party.get("employment_details")).put("employer_name", "Oakfield Motors Ltd");
            }
            case "shared-third" -> {
                jdbc.update("""
                    UPDATE respondent_accounts SET third_party_contact_id=930401
                    WHERE respondent_account_id=930002
                    """);
                ((ObjectNode) party.get("third_party_details")).put("reference", "HE/015");
            }
            default -> { }
        }
        var before = state();
        var request = putRequest().content(body.toString());
        if (scenario.equals("stale")) {
            request.headers(headers -> headers.set("If-Match", "\"6\""));
        }
        mvc.perform(request).andExpect(status().isConflict()).andExpect(header().doesNotExist("ETag"));
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void rejectsAmbiguousStoredRespondentsSafely() throws Exception {
        jdbc.update("""
            INSERT INTO respondent_account_parties
                (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
            VALUES (930103,930001,930012,'Respondent')
            """);
        mvc.perform(putRequest().content(json().toString())).andExpect(status().isInternalServerError());
        assertThat(version()).isEqualTo(7);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void unauthenticatedRequestIsUnauthorised() throws Exception {
        mvc.perform(put(PATH, 930001).contentType(MediaType.APPLICATION_JSON)
            .header("If-Match", "\"7\"").content(json().toString())).andExpect(status().isUnauthorized());
        verify(accounts, never()).findLockedById(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"no-permission", "view-only", "wrong-bu"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void usesPermissionSevenInTheStoredBusinessUnit(String scenario) throws Exception {
        var token = switch (scenario) {
            case "no-permission" -> DraftCasefileHttpFixture.token((short) 31003, 123L, "BUU-1", Set.<Permission>of());
            case "view-only" -> DraftCasefileHttpFixture.token((short) 31003, SEARCH_AND_VIEW_ACCOUNTS);
            default -> DraftCasefileHttpFixture.token((short) 31004, ACCOUNT_MAINTENANCE);
        };
        mvc.perform(putRequest().with(authentication(token)).header("Business-Unit-Id", 31004)
            .content(json().toString())).andExpect(status().isForbidden());
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "unavailable"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void featureMustBeExplicitlyEnabledBeforeAccountAccess(String state) throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false)))
            .thenAnswer(call -> state.equals("unavailable") ? call.getArgument(2) : false);
        mvc.perform(putRequest().content(json().toString())).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.title").value("Feature Disabled"));
        verify(accounts, never()).findLockedById(any());
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/xml"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void unsupportedResponseMediaIsNotAcceptable(String accept) throws Exception {
        mvc.perform(putRequest().accept(accept).content(json().toString())).andExpect(status().isNotAcceptable());
        verify(accounts, never()).findLockedById(any());
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void unsupportedRequestContentTypeIs415() throws Exception {
        mvc.perform(putRequest().contentType(MediaType.TEXT_PLAIN).content(json().toString()))
            .andExpect(status().isUnsupportedMediaType());
        verify(accounts, never()).findLockedById(any());
    }

    @ParameterizedTest
    @CsvSource({"timeout,408", "database,503"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void dataAccessFailuresAreSafeAndDoNotMutate(String failure, int expected, CapturedOutput output) throws Exception {
        if (failure.equals("timeout")) {
            doThrow(new QueryTimeoutException(PRIVATE)).when(accounts).findLockedById(930001L);
        } else {
            doThrow(new DataAccessResourceFailureException(PRIVATE)).when(accounts).findLockedById(930001L);
        }
        var response = mvc.perform(putRequest().content(json().toString())).andExpect(status().is(expected))
            .andExpect(header().doesNotExist("ETag")).andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain(PRIVATE, "daniel.turner", "AB123456C");
        assertThat(output.getAll()).doesNotContain(PRIVATE);
        assertThat(version()).isEqualTo(7);
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @CsvSource({"initialise,timeout,408", "finalise,timeout,408", "initialise,unavailable,503",
        "finalise,unavailable,503"})
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void auditDataAccessFailuresRetainCommonStatusAndRollBack(String stage, String failure, int expected,
                                                              CapturedOutput output) throws Exception {
        var exception = failure.equals("timeout") ? new QueryTimeoutException(PRIVATE)
            : new DataAccessResourceFailureException(PRIVATE);
        doThrow(exception).when(jdbc).update(startsWith("CALL public.p_audit_" + stage), any(Object[].class));
        var body = json();
        ((ObjectNode) body.at("/respondent_account_party/individual_details")).put("surname", "Wilson");
        var before = state();
        var response = mvc.perform(putRequest().content(body.toString())).andExpect(status().is(expected))
            .andExpect(header().doesNotExist("ETag")).andReturn().getResponse();
        assertThat(response.getContentAsString()).doesNotContain(PRIVATE);
        assertThat(output.getAll()).doesNotContain(PRIVATE);
        assertThat(state()).isEqualTo(before);
        verifyNoInteractions(logging);
    }

    private MockHttpServletRequestBuilder putRequest() {
        return put(PATH, 930001).with(authentication(
            DraftCasefileHttpFixture.token((short) 31003, ACCOUNT_MAINTENANCE)))
            .contentType(MediaType.APPLICATION_JSON).accept(MediaType.APPLICATION_JSON).header("If-Match", "\"7\"");
    }

    private Map<String, Object> state() {
        return Map.of("account", jdbc.queryForMap(
            "SELECT * FROM respondent_accounts WHERE respondent_account_id=930001"),
            "party", jdbc.queryForMap("SELECT * FROM parties WHERE party_id=930011"),
            "history", jdbc.queryForList("SELECT * FROM amendments"));
    }

    private long version() {
        return jdbc.queryForObject("SELECT version_number FROM respondent_accounts WHERE respondent_account_id=930001",
            Long.class);
    }

    private static Stream<String> requiredPaths() {
        var paths = new ArrayList<String>();
        collectRequired(json(), "", paths);
        return paths.stream();
    }

    private static void collectRequired(JsonNode node, String prefix, List<String> paths) {
        if (node instanceof ObjectNode object) {
            object.properties().forEach(entry -> {
                String path = prefix + "/" + entry.getKey();
                if (!entry.getKey().equals("alias_id")) {
                    paths.add(path);
                }
                collectRequired(entry.getValue(), path, paths);
            });
        } else if (node.isArray()) {
            for (int index = 0; index < node.size(); index++) {
                collectRequired(node.get(index), prefix + "/" + index, paths);
            }
        }
    }
}
