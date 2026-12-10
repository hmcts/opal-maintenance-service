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
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.core.io.ClassPathResource;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.BaseIntegrationTest;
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

import javax.sql.DataSource;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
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
@Sql(scripts = "/db/account-details/provisional-respondent-summary.sql",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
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
    private DataSource dataSource;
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
    void prepareOwnedProjection() {
        jdbc.update("DELETE FROM account_details_contract_fixture.respondent_summary");
        new ResourceDatabasePopulator(new ClassPathResource(
            "db/account-details/provisional-respondent-summary-data.sql")).execute(dataSource);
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
            UPDATE account_details_contract_fixture.respondent_summary SET
                respondent_account_id = 9000000001, version_number = 9000000002,
                respondent_party_id = 9000000003, respondent_title = 'Mr',
                respondent_restrict_personal_information = TRUE,
                respondent_address_line_2 = 'Synthetic second line',
                respondent_address_line_3 = 'Synthetic third line',
                respondent_address_line_4 = 'Synthetic fourth line',
                respondent_address_line_5 = 'Synthetic fifth line', respondent_postcode = 'ZZ1 1ZZ',
                respondent_country_id = 9000000004, applicant_account_party_id = 9000000005,
                applicant_account_id = 9000000006, applicant_party_id = 9000000007, applicant_title = 'Dr',
                applicant_organisation_name = 'Synthetic organisation',
                applicant_restrict_personal_information = TRUE,
                central_authority_id = 9000000008, central_authority_name = 'Synthetic authority'
            """);
        var rows = repository.findSummaries(9000000001L);
        assertThat(rows).singleElement().satisfies(projection -> {
            assertThat(projection.getRespondentAccountId()).isEqualTo(9000000001L);
            assertThat(projection.getBusinessUnitId()).isEqualTo((short) 31001);
            assertThat(projection.getVersionNumber()).isEqualTo(9000000002L);
            assertThat(projection.getRespondentPartyId()).isEqualTo(9000000003L);
            assertThat(projection.getRespondentTitle()).isEqualTo("Mr");
            assertThat(projection.getRespondentForenames()).isEqualTo("Synthetic");
            assertThat(projection.getRespondentSurname()).isEqualTo("Respondent");
            assertThat(projection.getRespondentBirthDate()).isEqualTo(LocalDate.of(1988, 2, 29));
            assertThat(projection.getRespondentRestrictPersonalInformation()).isTrue();
            assertThat(projection.getRespondentAddressLine1()).isEqualTo("Synthetic address");
            assertThat(projection.getRespondentAddressLine2()).isEqualTo("Synthetic second line");
            assertThat(projection.getRespondentAddressLine3()).isEqualTo("Synthetic third line");
            assertThat(projection.getRespondentAddressLine4()).isEqualTo("Synthetic fourth line");
            assertThat(projection.getRespondentAddressLine5()).isEqualTo("Synthetic fifth line");
            assertThat(projection.getRespondentPostcode()).isEqualTo("ZZ1 1ZZ");
            assertThat(projection.getRespondentCountryId()).isEqualTo(9000000004L);
            assertThat(projection.getRespondentCountryName()).isEqualTo("Synthetic Country");
            assertThat(projection.getRespondentPrimaryEmailAddress()).isEqualTo("respondent@example.invalid");
            assertThat(projection.getApplicantAccountPartyId()).isEqualTo(9000000005L);
            assertThat(projection.getApplicantAccountId()).isEqualTo(9000000006L);
            assertThat(projection.getApplicantAccountNumber()).isEqualTo("SYNTHETIC-APPLICANT");
            assertThat(projection.getApplicantPartyId()).isEqualTo(9000000007L);
            assertThat(projection.getApplicantOrganisation()).isFalse();
            assertThat(projection.getApplicantTitle()).isEqualTo("Dr");
            assertThat(projection.getApplicantForenames()).isEqualTo("Synthetic");
            assertThat(projection.getApplicantSurname()).isEqualTo("Applicant");
            assertThat(projection.getApplicantOrganisationName()).isEqualTo("Synthetic organisation");
            assertThat(projection.getApplicantRestrictPersonalInformation()).isTrue();
            assertThat(projection.getAccountComment()).isEqualTo("Synthetic development comment");
            assertThat(projection.getCentralAuthorityId()).isEqualTo(9000000008L);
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
        jdbc.update("""
            INSERT INTO account_details_contract_fixture.respondent_summary
                (respondent_account_id, business_unit_id, version_number, applicant_account_id)
            VALUES (900001, 31001, 7, 900042), (900001, 31001, 7, 900043)
            """);
        var rows = repository.findSummaries(900001L);
        assertThat(rows).hasSize(2);
        assertThat(rows).allSatisfy(row -> assertThat(row.getRespondentAccountId()).isEqualTo(900001L));
        assertThat(rows).extracting(row -> row.getApplicantAccountId()).doesNotHaveDuplicates();
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void returnsProjectionAndGoverningEtagWithoutChangingTheFixture(CapturedOutput output) throws Exception {
        var before = jdbc.queryForMap("SELECT * FROM account_details_contract_fixture.respondent_summary");
        final int logStart = output.getAll().length();
        JsonNode response = successfulGet();
        assertThat(response.get("respondent_account_id").asString()).isEqualTo("900001");
        assertThat(response.at("/individual_details/age").asString()).isEqualTo("38");
        assertThat(response.at("/individual_details/date_of_birth").asString()).isEqualTo("1988-02-29");
        assertThat(response.at("/individual_details/surname").asString()).isEqualTo("Respondent");
        assertThat(response.at("/address_details/address_line_1").asString()).isEqualTo("Synthetic address");
        assertThat(response.at("/contact_details/primary_email_address").asString())
            .isEqualTo("respondent@example.invalid");
        var applicant = response.get("applicant_account_party");
        assertThat(applicant.get("applicant_account_id").asString()).isEqualTo("900041");
        assertThat(applicant.at("/party_details/individual_details/surname").asString()).isEqualTo("Applicant");
        assertThat(applicant.has("contact_details")).isFalse();
        assertThat(applicant.has("address")).isFalse();
        assertThat(applicant.has("bank_account_details")).isFalse();
        assertThat(applicant.has("third_party_details")).isFalse();
        assertThat(applicant.at("/party_details/individual_details").has("age")).isFalse();
        assertThat(response.get("enforcement_status_summary").isNull()).isTrue();
        assertThat(response.get("comment").asString()).isEqualTo("Synthetic development comment");
        assertThat(response.at("/authority/remo_reference").asString()).isEqualTo("SYNTHETIC-REMO");
        assertThat(response.has("version_number")).isFalse();
        assertThat(jdbc.queryForMap("SELECT * FROM account_details_contract_fixture.respondent_summary"))
            .isEqualTo(before);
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
        jdbc.update("""
            UPDATE account_details_contract_fixture.respondent_summary SET
                respondent_account_id = ?, respondent_birth_date = NULL, respondent_country_id = ?,
                applicant_account_party_id = ?, applicant_account_id = ?, applicant_party_id = ?,
                respondent_address_line_2 = 'Synthetic line 2', respondent_address_line_3 = 'Synthetic line 3',
                respondent_address_line_4 = 'Synthetic line 4', respondent_address_line_5 = 'Synthetic line 5',
                central_authority_id = ?, central_authority_name = 'Synthetic Authority'
            """, id, id, id, id, id, id);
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
        assertConsultations(List.of("900011", expected));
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
        "missing-party-id"})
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
                jdbc.update("""
                    INSERT INTO account_details_contract_fixture.respondent_summary
                        (respondent_account_id, business_unit_id, version_number)
                    VALUES (900001, 31001, 7)
                    """);
                if (failure.equals("ambiguous-denied")) {
                    request = get(PATH, 900001L).with(authentication(
                        DraftCasefileHttpFixture.token((short) 31002, SEARCH_AND_VIEW_ACCOUNTS)));
                    expected = 403;
                } else {
                    expected = 500;
                }
            }
            case "missing-party-id" -> {
                jdbc.update("""
                    UPDATE account_details_contract_fixture.respondent_summary SET respondent_party_id = NULL
                    """);
                expected = 500;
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
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void publicationFailuresPreserveTheSuccessfulResponseAndDoNotRepeatTheRead(
        boolean throwsException
    ) throws Exception {
        if (throwsException) {
            when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException(PRIVATE));
        } else {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        }
        // Capture emitted events directly rather than racing the asynchronous console appender.
        Logger logger = (Logger) LoggerFactory.getLogger(RespondentAccountPersonalDataLoggingListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThat(successfulGet().get("respondent_account_id").asString()).isEqualTo("900001");
            verify(repository).findSummaries(900001L);
            verify(logging, times(2)).personalDataAccessLogAsync(any());
            assertThat(appender.list).hasSize(2).allSatisfy(entry -> {
                assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
                assertThat(entry.getFormattedMessage())
                    .contains("publication failed", "View Account Details", "operation_id=")
                    .doesNotContain(PRIVATE, "respondent@example.invalid", "Synthetic address");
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
    void committedReadPublishesOnlyAfterTheTransactionCommits() {
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            var transaction = new TransactionTemplate(transactionManager);
            transaction.setReadOnly(true);
            transaction.executeWithoutResult(status -> {
                service.getAtAGlance(900001L);
                verifyNoInteractions(logging);
            });
            verify(logging, times(2)).personalDataAccessLogAsync(any());
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void incompleteSummaryFailsWithoutConsultationCalls() throws Exception {
        jdbc.update("DELETE FROM account_details_contract_fixture.respondent_summary");
        jdbc.update("""
            INSERT INTO account_details_contract_fixture.respondent_summary
                (respondent_account_id, business_unit_id, version_number)
            VALUES (900001, 31001, 7)
            """);
        mvc.perform(get(PATH, 900001L).with(authentication(token())))
            .andExpect(status().isInternalServerError()).andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(strings = {"respondent_forenames", "respondent_surname", "respondent_address_line_1",
        "respondent_country_id", "applicant_account_id", "applicant_party_id", "applicant_account_number",
        "applicant_forenames", "applicant_surname", "applicant_organisation_name", "central_authority_id",
        "central_authority_name"})
    @JiraStory("PO-11776")
    @JiraEpic("PO-6507")
    void incompleteStoredDataReturnsSafeServerErrorWithoutConsultation(String column, CapturedOutput output)
        throws Exception {
        if (column.equals("applicant_organisation_name")) {
            jdbc.update("UPDATE account_details_contract_fixture.respondent_summary SET applicant_organisation = TRUE");
        } else if (column.startsWith("central_authority_")) {
            jdbc.update("""
                UPDATE account_details_contract_fixture.respondent_summary
                SET central_authority_id = 900071, central_authority_name = 'Synthetic authority'
                """);
        }
        jdbc.update("UPDATE account_details_contract_fixture.respondent_summary SET " + column + " = NULL");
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
        jdbc.update("UPDATE account_details_contract_fixture.respondent_summary SET applicant_organisation = NULL");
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
            UPDATE account_details_contract_fixture.respondent_summary SET
                respondent_title = NULL, respondent_birth_date = NULL,
                respondent_restrict_personal_information = NULL, respondent_country_name = NULL,
                respondent_primary_email_address = NULL, applicant_account_party_id = NULL,
                applicant_title = NULL, applicant_restrict_personal_information = NULL,
                applicant_primary_email_address = NULL, account_comment = NULL,
                remo_reference = NULL, ca_reference = NULL
            """);
        var response = successfulGet();
        assertThat(response.at("/individual_details").has("date_of_birth")).isFalse();
        assertThat(response.at("/individual_details").has("age")).isFalse();
        assertThat(response.has("contact_details")).isFalse();
        assertThat(response.at("/address_details/country_id").asString()).isEqualTo("900021");
        assertThat(response.at("/address_details").has("country_name")).isFalse();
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
            UPDATE account_details_contract_fixture.respondent_summary SET applicant_organisation = TRUE,
                applicant_organisation_name = 'Synthetic Organisation',
                applicant_primary_email_address = 'sarah.turner@example.com'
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
                UPDATE account_details_contract_fixture.respondent_summary SET applicant_organisation = TRUE,
                    applicant_organisation_name = 'Synthetic Organisation'
                """);
            case "same-party" -> jdbc.update("""
                UPDATE account_details_contract_fixture.respondent_summary SET applicant_party_id = 900011
                """);
            default -> throw new IllegalArgumentException("Unexpected projection case");
        }
        assertThat(successfulGet().at("/applicant_account_party").has("contact_details")).isFalse();
        switch (projection) {
            case "same-party" -> assertConsultations(List.of("900011", "900011"));
            default -> assertConsultations(List.of("900011"));
        }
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
                assertThat(identifier.getType().getType()).isEqualTo("RM_PARTY_ID");
            });
            assertThat(JSON.writeValueAsString(entry)).doesNotContain("example.invalid", "Synthetic address",
                "Synthetic development comment", "1988-02-29");
        }
    }
}
