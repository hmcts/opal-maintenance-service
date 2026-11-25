package uk.gov.hmcts.opal.controllers;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.common.exception.DownstreamServiceUnavailableException;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.logging.RespondentAccountPersonalDataLoggingListener;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.mapper.RespondentAccountSummaryMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountSummaryRepository;
import uk.gov.hmcts.opal.service.RespondentAccountService;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;

@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false",
    "management.health.redis.enabled=false",
    "launchdarkly.enabled=true",
    "launchdarkly.sdk-key=synthetic-test-context",
    "spring.jpa.open-in-view=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts = "/db/account-details/respondent-summary-data.sql",
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
class RespondentAccountGetIntegrationTest extends BaseIntegrationTest {

    private static final String FLAG = "release-1c-rm-account-details";
    private static final String PATH = "/respondent-accounts/{id}/at-a-glance";
    private static final String PRIVATE = "SYNTHETIC_PRIVATE_ACCOUNT_VALUE";
    private static final Instant NOW = Instant.parse("2026-03-01T00:00:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private RespondentAccountService service;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private org.springframework.context.ApplicationEventPublisher events;
    @MockitoSpyBean
    private RespondentAccountSummaryRepository repository;
    @MockitoSpyBean
    private RespondentAccountSummaryMapper mapper;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;

    @BeforeEach
    void prepareRequest() {
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        clearInvocations(repository, logging, launchDarkly);
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void mapsNativeProjectionAliasesAndPostgresqlTypes() {
        jdbc.update("""
            UPDATE public.respondent_accounts SET version_number = 9000000002 WHERE respondent_account_id = 900001
            """);
        jdbc.update("""
            UPDATE public.parties SET title = 'Mr', restrict_personal_information = TRUE, postcode = 'ZZ1 1ZZ'
            WHERE party_id = 900011
            """);
        jdbc.update("""
            UPDATE public.parties SET title = 'Dr', restrict_personal_information = TRUE,
                organisation_name = 'Synthetic organisation' WHERE party_id = 900051
            """);
        addAuthorityLink(901201, 900071);
        var rows = repository.findSummaries(900001L);
        assertThat(rows).singleElement().satisfies(projection -> {
            assertThat(projection.getRespondentAccountId()).isEqualTo(900001L);
            assertThat(projection.getBusinessUnitId()).isEqualTo((short) 31001);
            assertThat(projection.getVersionNumber()).isEqualTo(9000000002L);
            assertThat(projection.getRespondentPartyId()).isEqualTo(900011L);
            assertThat(projection.getRespondentTitle()).isEqualTo("Mr");
            assertThat(projection.getRespondentForenames()).isEqualTo("Synthetic");
            assertThat(projection.getRespondentSurname()).isEqualTo("Respondent");
            assertThat(projection.getRespondentBirthDate()).isEqualTo(LocalDate.of(1988, 2, 29));
            assertThat(projection.getRespondentRestrictPersonalInformation()).isTrue();
            assertThat(projection.getRespondentAddressLine1()).isEqualTo("Synthetic address");
            assertThat(projection.getRespondentAddressLine2()).isEqualTo("Synthetic line 2");
            assertThat(projection.getRespondentAddressLine3()).isEqualTo("Synthetic line 3");
            assertThat(projection.getRespondentAddressLine4()).isEqualTo("Synthetic line 4");
            assertThat(projection.getRespondentAddressLine5()).isEqualTo("Synthetic line 5");
            assertThat(projection.getRespondentPostcode()).isEqualTo("ZZ1 1ZZ");
            assertThat(projection.getRespondentCountryId()).isEqualTo(900021L);
            assertThat(projection.getRespondentCountryName()).isEqualTo("Synthetic Country");
            assertThat(projection.getRespondentPrimaryEmailAddress()).isEqualTo("respondent@example.invalid");
            assertThat(projection.getApplicantAccountPartyId()).isEqualTo(900031L);
            assertThat(projection.getApplicantAccountId()).isEqualTo(900041L);
            assertThat(projection.getApplicantAccountNumber()).isEqualTo("SYNTHETIC-APPLICANT");
            assertThat(projection.getApplicantPartyId()).isEqualTo(900051L);
            assertThat(projection.getApplicantOrganisation()).isFalse();
            assertThat(projection.getApplicantTitle()).isEqualTo("Dr");
            assertThat(projection.getApplicantForenames()).isEqualTo("Synthetic");
            assertThat(projection.getApplicantSurname()).isEqualTo("Applicant");
            assertThat(projection.getApplicantOrganisationName()).isEqualTo("Synthetic organisation");
            assertThat(projection.getApplicantRestrictPersonalInformation()).isTrue();
            assertThat(projection.getAccountComment()).isEqualTo("Synthetic development comment");
            assertThat(projection.getCentralAuthorityId()).isEqualTo(900071L);
            assertThat(projection.getCentralAuthorityName()).isEqualTo("Synthetic authority");
            assertThat(projection.getRemoReference()).isEqualTo("SYNTHETIC-REMO");
            assertThat(projection.getCaReference()).isEqualTo("SYNTHETIC-AUTHORITY");
        });
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void limitsSummaryRowsWhilePreservingDistinctRelationshipsForTheSameAccount() {
        addAuthorityLink(901201, 900071);
        addAuthorityLink(901301, 9007199254740993L);
        addAuthorityLink(901302, Long.MAX_VALUE);
        var rows = repository.findSummaries(900001L);
        assertThat(rows).hasSize(2);
        assertThat(rows).allSatisfy(row -> assertThat(row.getRespondentAccountId()).isEqualTo(900001L));
        assertThat(rows).extracting(row -> row.getCentralAuthorityId()).doesNotHaveDuplicates();
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void returnsProjectionAndGoverningEtagWithoutChangingTheFixture(CapturedOutput output) throws Exception {
        String storedSummary = "SELECT * FROM public.v_respondent_accounts_summary WHERE respondent_account_id = ?";
        var before = jdbc.queryForMap(storedSummary, 900001L);
        final int logStart = output.getAll().length();
        JsonNode response = successfulGet();
        assertThat(response.get("respondent_account_id").asString()).isEqualTo("900001");
        assertThat(response.at("/individual_details/age").asString()).isEqualTo("38");
        assertThat(response.at("/individual_details/date_of_birth").asString()).isEqualTo("1988-02-29");
        assertThat(response.at("/individual_details/surname").asString()).isEqualTo("Respondent");
        assertThat(response.at("/individual_details/forenames").asString()).isEqualTo("Synthetic");
        assertThat(response.at("/address_details/address_line_1").asString()).isEqualTo("Synthetic address");
        assertThat(response.at("/contact_details/primary_email_address").asString())
            .isEqualTo("respondent@example.invalid");
        var applicant = response.get("applicant_account_party");
        assertThat(applicant.get("applicant_account_id").asString()).isEqualTo("900041");
        assertThat(applicant.at("/party_details/individual_details/surname").asString()).isEqualTo("Applicant");
        assertThat(applicant.at("/party_details/individual_details/forenames").asString()).isEqualTo("Synthetic");
        assertThat(applicant.has("contact_details")).isFalse();
        assertThat(applicant.has("address")).isFalse();
        assertThat(applicant.has("bank_account_details")).isFalse();
        assertThat(applicant.has("third_party_details")).isFalse();
        assertThat(applicant.at("/party_details/individual_details").has("age")).isFalse();
        assertThat(response.get("enforcement_status_summary").isNull()).isTrue();
        assertThat(response.get("comment").asString()).isEqualTo("Synthetic development comment");
        assertThat(response.at("/authority/remo_reference").asString()).isEqualTo("SYNTHETIC-REMO");
        assertThat(response.has("version_number")).isFalse();
        assertThat(jdbc.queryForMap(storedSummary, 900001L)).isEqualTo(before);
        assertConsultations(List.of("900011", "900051"));
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
        assertThat(output.getAll().substring(logStart)).doesNotContain("respondent@example.invalid",
            "applicant@example.invalid", "Synthetic address", "Synthetic development comment");
    }

    @ParameterizedTest
    @CsvSource({
        "9007199254740993,9007199254740993",
        "9223372036854775807,9223372036854775807"
    })
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void preservesBigintIdentifiersAsStringsThroughPostgresqlAndHttp(long id, String expected) throws Exception {
        var result = mvc.perform(get(PATH, id).with(authentication(token())).header("X-User-IP", "192.0.2.1"))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\"")).andReturn();
        var response = JSON.readTree(result.getResponse().getContentAsString());
        for (String path : new String[] {"/respondent_account_id", "/address_details/country_id",
            "/applicant_account_party/applicant_account_party_id", "/applicant_account_party/applicant_party_id",
            "/applicant_account_party/applicant_account_id", "/authority/central_authority_id"}) {
            assertThat(response.at(path).isString()).as(path).isTrue();
            assertThat(response.at(path).asString()).as(path).isEqualTo(expected);
        }
        assertThat(response.at("/individual_details").has("age")).isFalse();
        assertThat(response.at("/address_details/address_line_5").asString()).isEqualTo("Synthetic line 5");
        assertThat(response.get("enforcement_status_summary").isNull()).isTrue();
        assertConsultations(List.of(id == Long.MAX_VALUE ? "900013" : "900012", expected));
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "unavailable"})
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void disabledAndUnavailableFlagsPreventAllAccountProcessing(String state) throws Exception {
        if (state.equals("unavailable")) {
            when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false)))
                .thenAnswer(invocation -> invocation.getArgument(2));
        } else {
            when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(false);
        }
        mvc.perform(get(PATH, 900001L).with(authentication(token())))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Feature Disabled"));
        verifyNoInteractions(repository, logging);
        verify(launchDarkly).boolVariation(eq(FLAG), any(LDContext.class), eq(false));
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/xml"})
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void unsupportedSummaryAcceptReturnsSafeProblemBeforeAccountAccess(String accept) throws Exception {
        var response = mvc.perform(get(PATH, 900001L).with(authentication(token())).accept(accept))
            .andExpect(status().isNotAcceptable())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/not-acceptable"))
            .andExpect(jsonPath("$.title").value("Not Acceptable"))
            .andExpect(jsonPath("$.detail").value("The requested media type cannot be produced by the server"))
            .andExpect(jsonPath("$.status").value(406))
            .andExpect(jsonPath("$.instance").isNotEmpty())
            .andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andExpect(jsonPath("$.retriable").value(false))
            .andExpect(jsonPath("$.individual_details").doesNotExist())
            .andReturn().getResponse();
        assertThat(response.getHeader("operation_id")).isNotBlank();
        assertThat(response.getContentAsString()).contains(response.getHeader("operation_id"));
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"unauthenticated", "permission", "other-unit", "missing", "invalid", "zero",
        "negative", "overflow", "accept", "database", "timeout", "preparation", "ambiguous", "ambiguous-denied",
        "missing-party-id", "missing-party-denied"})
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void rejectsFailedReadsWithoutConsultationOrSensitiveDiagnostics(String failure, CapturedOutput output)
        throws Exception {
        var request = get(PATH, 900001L).with(authentication(token()));
        int expected;
        switch (failure) {
            case "unauthenticated" -> {
                request = get(PATH, 900001L);
                expected = 401;
            }
            case "permission" -> {
                request = get(PATH, 900001L).with(authentication(DraftCasefileHttpFixture.token((short) 31001)));
                expected = 403;
            }
            case "other-unit" -> {
                request = get(PATH, 900001L).with(authentication(
                    DraftCasefileHttpFixture.token((short) 31002, SEARCH_AND_VIEW_ACCOUNTS)));
                expected = 403;
            }
            case "missing" -> {
                request = get(PATH, 999999L).with(authentication(token()));
                expected = 404;
            }
            case "invalid", "zero", "negative", "overflow" -> {
                String invalid = switch (failure) {
                    case "invalid" -> PRIVATE;
                    case "zero" -> "0";
                    case "negative" -> "-1";
                    default -> "9223372036854775808";
                };
                request = get(PATH, invalid).with(authentication(token()));
                expected = 400;
            }
            case "accept" -> {
                request.accept(MediaType.TEXT_PLAIN);
                expected = 406;
            }
            case "database" -> {
                doThrow(new DataAccessResourceFailureException(PRIVATE)).when(repository).findSummaries(900001L);
                expected = 503;
            }
            case "timeout" -> {
                doThrow(new QueryTimeoutException(PRIVATE)).when(repository).findSummaries(900001L);
                expected = 408;
            }
            case "preparation" -> {
                doThrow(new IllegalStateException(PRIVATE)).when(mapper).toResponse(any(), any());
                expected = 500;
            }
            case "ambiguous", "ambiguous-denied" -> {
                addAuthorityLink(901201, 900071);
                addAuthorityLink(901301, 9007199254740993L);
                if (failure.equals("ambiguous-denied")) {
                    request = get(PATH, 900001L).with(authentication(
                        DraftCasefileHttpFixture.token((short) 31002, SEARCH_AND_VIEW_ACCOUNTS)));
                    expected = 403;
                } else {
                    expected = 500;
                }
            }
            case "missing-party-id", "missing-party-denied" -> {
                jdbc.update("""
                    DELETE FROM public.respondent_account_parties
                    WHERE respondent_account_id = 900001 AND association_type = 'Respondent'
                    """);
                if (failure.equals("missing-party-denied")) {
                    request = get(PATH, 900001L).with(authentication(
                        DraftCasefileHttpFixture.token((short) 31002, SEARCH_AND_VIEW_ACCOUNTS)));
                    expected = 403;
                } else {
                    expected = 500;
                }
            }
            default -> throw new IllegalArgumentException("Unexpected test case");
        }
        int logStart = output.getAll().length();
        String body = mvc.perform(request).andExpect(status().is(expected))
            .andExpect(header().doesNotExist("ETag")).andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(PRIVATE, "Synthetic address", "respondent@example.invalid");
        assertThat(output.getAll().substring(logStart)).doesNotContain(PRIVATE, "Synthetic address");
        verifyNoInteractions(logging);
        if (failure.startsWith("ambiguous")) {
            verifyNoInteractions(mapper);
        }
    }

    @ParameterizedTest
    @CsvSource({"Respondent,false", "Respondent,true", "Applicant,false", "Applicant,true"})
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void rejectedConsultationWithholdsTheAccountAndStopsPublication(String failedRole, boolean throwsException)
        throws Exception {
        String failedOperation = "View Account Details - " + failedRole;
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(call -> {
            PersonalDataProcessingLogDetails details = call.getArgument(0);
            if (!failedOperation.equals(details.getBusinessIdentifier())) {
                return true;
            }
            if (throwsException) {
                throw new IllegalStateException(PRIVATE);
            }
            return false;
        });
        // Capture emitted events directly rather than racing the asynchronous console appender.
        Logger logger = (Logger) LoggerFactory.getLogger(RespondentAccountPersonalDataLoggingListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            var response = mvc.perform(get(PATH, 900001L).with(authentication(token())))
                .andExpect(status().isServiceUnavailable())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().doesNotExist("ETag"))
                .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/downstream-service-unavailable"))
                .andExpect(jsonPath("$.title").value("Service Unavailable"))
                .andExpect(jsonPath("$.status").value(503))
                .andExpect(jsonPath("$.detail").value("The personal data logging queue is currently unavailable"))
                .andExpect(jsonPath("$.retriable").value(false))
                .andReturn().getResponse();
            String operationId = response.getHeader("operation_id");
            assertThat(operationId).isNotBlank();
            var problem = JSON.readTree(response.getContentAsString());
            assertThat(problem.propertyNames()).containsExactlyInAnyOrder(
                "type", "title", "status", "detail", "retriable", "operation_id", "instance");
            assertThat(problem.path("operation_id").asString()).isEqualTo(operationId);
            assertThat(problem.path("instance").asString()).isEqualTo("https://hmcts.gov.uk/problems/instance/"
                + operationId);
            verify(repository).findSummaries(900001L);
            var operations = "Respondent".equals(failedRole) ? List.of(failedOperation)
                : List.of("View Account Details - Respondent", failedOperation);
            var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
            verify(logging, times(operations.size())).personalDataAccessLogAsync(capture.capture());
            assertThat(capture.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
                .containsExactlyElementsOf(operations);
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
                assertThat(entry.getFormattedMessage())
                    .isEqualTo("Personal data logging publication failed: operation=" + failedOperation
                        + " operation_id=" + operationId);
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void readRollbackSuppressesExternalPublicationAndOutsideTransactionEventsAreIgnored() {
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            var transaction = new TransactionTemplate(transactionManager);
            transaction.setReadOnly(true);
            transaction.executeWithoutResult(status -> {
                service.getAtAGlance(900001L);
                verifyNoInteractions(logging);
                status.setRollbackOnly();
            });
            verifyNoInteractions(logging);
            events.publishEvent(new RespondentAccountPersonalDataEvent(123L, "192.0.2.1", NOW,
                "synthetic-operation-id", Map.of(ParticipantCategory.RESPONDENT, List.of(900011L))));
            verifyNoInteractions(logging);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void rejectedConsultationRollsBackTheReadTransaction() {
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
            var transaction = new TransactionTemplate(transactionManager);
            transaction.setReadOnly(true);
            var outcome = mock(TransactionSynchronization.class);
            assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                TransactionSynchronizationManager.registerSynchronization(outcome);
                service.getAtAGlance(900001L);
                verifyNoInteractions(logging);
            })).isInstanceOf(DownstreamServiceUnavailableException.class);
            verify(outcome).afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK);
            verify(logging).personalDataAccessLogAsync(any());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void incompleteSummaryFailsWithoutConsultationCalls() throws Exception {
        jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id = 900031");
        mvc.perform(get(PATH, 900001L).with(authentication(token())))
            .andExpect(status().isInternalServerError()).andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @CsvSource({
        "900011, /individual_details, Respondent",
        "900051, /applicant_account_party/party_details/individual_details, Applicant"
    })
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void returnsNullForenamesForAnIndividualWithOnlyASurname(long partyId, String path, String surname)
        throws Exception {
        jdbc.update("UPDATE public.parties SET forenames = NULL WHERE party_id = ?", partyId);

        var individual = successfulGet().at(path);
        assertThat(individual.path("forenames").isNull()).isTrue();
        assertThat(individual.path("surname").asString()).isEqualTo(surname);
        assertConsultations(List.of("900011", "900051"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"respondent-surname", "applicant-surname", "applicant-organisation-name"})
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void incompleteStoredDataReturnsSafeServerErrorWithoutConsultation(String missing, CapturedOutput output)
        throws Exception {
        switch (missing) {
            case "respondent-surname" -> jdbc.update("UPDATE parties SET surname = NULL WHERE party_id = 900011");
            case "applicant-surname" -> jdbc.update("UPDATE parties SET surname = NULL WHERE party_id = 900051");
            case "applicant-organisation-name" ->
                jdbc.update("UPDATE parties SET organisation = TRUE, organisation_name = NULL WHERE party_id = 900051");
            default -> throw new IllegalArgumentException("Unexpected missing field");
        }
        int logStart = output.getAll().length();
        String body = mvc.perform(get(PATH, 900001L).with(authentication(token())))
            .andExpect(status().isInternalServerError()).andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.title").value("Internal Server Error"))
            .andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("Synthetic", "respondent@example.invalid", "applicant@example.invalid");
        assertThat(output.getAll().substring(logStart))
            .doesNotContain("Synthetic address", "respondent@example.invalid", "applicant@example.invalid");
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void nullStoredOrganisationFlagReturnsAnIndividualWithFalseFlag() throws Exception {
        jdbc.update("UPDATE public.parties SET organisation = NULL WHERE party_id = 900051");
        var party = successfulGet().at("/applicant_account_party/party_details");
        assertThat(party.path("organisation").isBoolean()).isTrue();
        assertThat(party.path("organisation").asBoolean()).isFalse();
        assertThat(party.at("/individual_details/surname").asString()).isEqualTo("Applicant");
        assertThat(party.has("organisation_details")).isFalse();
        assertConsultations(List.of("900011", "900051"));
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void validSummaryWithOptionalDataAbsentStillReturnsBothParties() throws Exception {
        jdbc.update("""
            UPDATE public.parties SET title = NULL, birth_date = NULL, email_1 = NULL WHERE party_id = 900011
            """);
        jdbc.update("""
            UPDATE public.respondent_accounts SET account_comment = NULL, remo_reference = NULL, ca_reference = NULL
            WHERE respondent_account_id = 900001
            """);
        var response = successfulGet();
        assertThat(response.at("/individual_details").has("date_of_birth")).isFalse();
        assertThat(response.at("/individual_details").has("age")).isFalse();
        assertThat(response.has("contact_details")).isFalse();
        assertThat(response.at("/address_details/country_id").asString()).isEqualTo("900021");
        assertThat(response.at("/address_details/country_name").asString()).isEqualTo("Synthetic Country");
        assertThat(response.at("/applicant_account_party").has("contact_details")).isFalse();
        assertThat(response.at("/applicant_account_party/party_details/individual_details/surname").asString())
            .isEqualTo("Applicant");
        assertConsultations(List.of("900011", "900051"));
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void purelyOrganisationalApplicantDoesNotProduceAnIndividualConsultation() throws Exception {
        jdbc.update("""
            UPDATE public.parties SET organisation = TRUE, organisation_name = 'Synthetic Organisation'
            WHERE party_id = 900051
            """);
        var response = successfulGet();
        var applicant = response.get("applicant_account_party");
        assertThat(applicant.at("/party_details").has("individual_details")).isFalse();
        assertThat(applicant.has("contact_details")).isFalse();
        assertThat(response.at("/contact_details/primary_email_address").asString())
            .isEqualTo("respondent@example.invalid");
        assertConsultations(List.of("900011"));
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void operationalEndpointsRemainPublic() throws Exception {
        mvc.perform(get("/")).andExpect(status().isOk());
        mvc.perform(get("/health")).andExpect(status().isOk());
        mvc.perform(get("/prometheus")).andExpect(status().isOk());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void recordsRequestIpWithoutAForwardedHeaderOrAuthenticationDetails() throws Exception {
        mvc.perform(get(PATH, 900001L).with(authentication(token())).with(request -> {
            request.setRemoteAddr("192.0.2.77");
            return request;
        })).andExpect(status().isOk());
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(2)).personalDataAccessLogAsync(capture.capture());
        assertThat(capture.getAllValues()).allSatisfy(entry ->
            assertThat(entry.getIpAddress()).isEqualTo("192.0.2.77"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"organisation-contact", "same-party"})
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void consultationGroupsFollowReturnedDataAndKeepRoleBoundaries(String projection) throws Exception {
        switch (projection) {
            case "organisation-contact" -> jdbc.update("""
                UPDATE public.parties SET organisation = TRUE, organisation_name = 'Synthetic Organisation'
                WHERE party_id = 900051
                """);
            case "same-party" -> jdbc.update("""
                UPDATE public.creditor_accounts SET minor_creditor_party_id = 900011 WHERE creditor_account_id = 900041
                """);
            default -> throw new IllegalArgumentException("Unexpected projection case");
        }
        assertThat(successfulGet().at("/applicant_account_party").has("contact_details")).isFalse();
        switch (projection) {
            case "same-party" -> assertConsultations(List.of("900011", "900011"));
            default -> assertConsultations(List.of("900011"));
        }
    }

    private void addAuthorityLink(long linkId, long authorityId) {
        jdbc.update("""
            INSERT INTO public.respondent_account_parties
                (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
            VALUES (?, 900001, ?, 'Central Authority')
            """, linkId, authorityId);
    }

    private JsonNode successfulGet() throws Exception {
        String body = mvc.perform(get(PATH, 900001L).with(authentication(token())).header("X-User-IP", "192.0.2.1"))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andReturn().getResponse().getContentAsString();
        return JSON.readTree(body);
    }

    private static uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken token() {
        return DraftCasefileHttpFixture.token((short) 31001, SEARCH_AND_VIEW_ACCOUNTS);
    }

    private void assertConsultations(List<String> expectedIds) {
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(expectedIds.size())).personalDataAccessLogAsync(capture.capture());
        for (int i = 0; i < expectedIds.size(); i++) {
            var entry = capture.getAllValues().get(i);
            String expectedId = expectedIds.get(i);
            assertThat(entry.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
            assertThat(entry.getBusinessIdentifier()).isEqualTo("View Account Details - "
                + (i == 0 ? "Respondent" : "Applicant"));
            assertThat(entry.getCreatedAt()).isEqualTo(NOW.atOffset(ZoneOffset.UTC));
            assertThat(entry.getCreatedBy().getIdentifier()).isEqualTo("123");
            assertThat(entry.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(entry.getIpAddress()).isEqualTo("192.0.2.1");
            assertThat(entry.getIndividuals()).singleElement().satisfies(identifier -> {
                assertThat(identifier.getIdentifier()).isEqualTo(expectedId);
                assertThat(identifier.getType().getType()).isEqualTo("RM_PARTY");
            });
            assertThat(JSON.writeValueAsString(entry)).doesNotContain("example.invalid", "Synthetic address",
                "Synthetic development comment", "1988-02-29");
        }
    }
}
