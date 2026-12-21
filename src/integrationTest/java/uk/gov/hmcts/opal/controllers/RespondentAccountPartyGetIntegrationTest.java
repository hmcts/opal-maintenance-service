package uk.gov.hmcts.opal.controllers;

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
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestContextHolder;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.logging.ConsultationLogger;
import uk.gov.hmcts.opal.logging.RespondentAccountPersonalDataLoggingListener;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.mapper.RespondentAccountPartyMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyRepository;
import uk.gov.hmcts.opal.service.RespondentAccountService;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.gov.hmcts.opal.support.RespondentAccountPartyDatabaseFixture;
import uk.gov.hmcts.opal.support.RespondentAccountSqlCaptureConfiguration.StatementCapture;
import uk.gov.hmcts.opal.support.RespondentAccountSqlCaptureConfiguration;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
@ExtendWith(OutputCaptureExtension.class)
@Import(RespondentAccountSqlCaptureConfiguration.class)
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true",
    "launchdarkly.sdk-key=synthetic-party-context",
    "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts = "/db/account-details/provisional-respondent-party.sql",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
class RespondentAccountPartyGetIntegrationTest extends BaseIntegrationTest {

    private static final String PATH = "/respondent-accounts/{account}/respondent-account-party";
    private static final String FLAG = "release-1c-rm-account-details";
    private static final String PRIVATE = "SYNTHETIC_PRIVATE_ACCOUNT_VALUE";
    private static final Instant NOW = Instant.parse("2026-03-01T00:30:00Z");
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private StatementCapture capture;
    @Autowired
    private RespondentAccountService service;
    @Autowired
    private ApplicationEventPublisher events;
    @MockitoSpyBean
    private RespondentAccountPartyRepository repository;
    @MockitoSpyBean
    private RespondentAccountPartyMapper mapper;
    @MockitoSpyBean
    private RespondentAccountResponseValidator validator;
    @MockitoSpyBean
    private ConsultationLogger consultationLogger;
    @MockitoBean
    private LDClientInterface launchDarkly;
    @MockitoBean
    private LoggingService logging;
    @MockitoBean
    private Clock clock;

    @BeforeEach
    void prepareOwnedGraph() {
        new RespondentAccountPartyDatabaseFixture(dataSource, jdbc, transactions).reset();
        when(clock.instant()).thenReturn(NOW);
        when(clock.getZone()).thenReturn(ZoneOffset.UTC);
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        capture.clear();
        clearInvocations(repository, mapper, validator, consultationLogger, logging, clock, launchDarkly);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void returnsCompletePartyWithExactIdentitiesAndVersion() throws Exception {
        var body = successfulGet();
        assertThat(body.get("respondent_account_id").asString()).isEqualTo("920001");
        var party = body.get("respondent_account_party");
        assertThat(party.get("respondent_account_party_id").asString()).isEqualTo("920101");
        assertThat(party.get("party_id").asString()).isEqualTo("920011");
        var individual = party.get("individual_details");
        assertThat(individual.get("title").asString()).isEqualTo("Mr");
        assertThat(individual.get("forenames").asString()).isEqualTo("Synthetic");
        assertThat(individual.get("surname").asString()).isEqualTo("Respondent");
        assertThat(individual.get("date_of_birth").asString()).isEqualTo("2000-03-01");
        assertThat(individual.get("age").asString()).isEqualTo("26");
        assertThat(individual.get("national_insurance_number").asString()).isEqualTo("SYNTHETIC");
        assertThat(individual.get("other_personal_information").asString()).isEqualTo("Synthetic other information");
        assertThat(individual.get("restrict_personal_information").asBoolean()).isTrue();
        assertThat(individual.get("restriction_reason").asString()).isEqualTo("Synthetic restriction reason");
        assertThat(individual.get("aliases").size()).isZero();
        assertAddress(party.get("address_details"), "Synthetic Address ", "ZZ3 3ZZ", "920021", "Synthetic Country");
        assertThat(party.at("/contact_details/primary_email_address").asString()).isEqualTo("primary@example.com");
        assertThat(party.at("/contact_details/secondary_email_address").asString()).isEqualTo("secondary@example.com");
        assertThat(party.at("/contact_details/main_telephone_number").asString()).isEqualTo("01632 960001");
        assertThat(party.at("/contact_details/other_telephone_number").asString()).isEqualTo("01632 960002");
        var employer = party.get("employment_details");
        assertThat(employer.get("employer_name").asString()).isEqualTo("Synthetic Employer");
        assertThat(employer.get("employee_reference").asString()).isEqualTo("Synthetic Employee");
        assertThat(employer.get("employer_email_address").asString()).isEqualTo("employer@example.com");
        assertThat(employer.get("employer_telephone_number").asString()).isEqualTo("01632 960003");
        assertAddress(employer.get("employer_address"), "Synthetic Work ", "ZZ1 1ZZ",
            "920022", "Synthetic Work Country");
        var thirdParty = party.get("third_party_details");
        assertThat(thirdParty.get("name").asString()).isEqualTo("Synthetic Contact");
        assertThat(thirdParty.get("relationship").asString()).isEqualTo("Synthetic relation");
        assertThat(thirdParty.get("reference").asString()).isEqualTo("Synthetic contact reference");
        assertAddress(thirdParty.get("address"), "Synthetic Contact ", "ZZ2 2ZZ",
            "920023", "Synthetic Contact Country");
        assertConsultations(true, true);
        verify(repository).findParty(920001L);
        verify(clock).instant();
        assertThat(capture.accountSelects()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({"false,false", "false,true", "true,false", "true,true"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void returnsEachOptionalGroupCombination(boolean employer, boolean thirdParty) throws Exception {
        if (!employer) {
            jdbc.update("UPDATE public.respondent_accounts SET debtor_detail_id=NULL "
                + "WHERE respondent_account_id=920001");
        }
        if (!thirdParty) {
            jdbc.update("UPDATE public.respondent_accounts SET third_party_contact_id=NULL "
                + "WHERE respondent_account_id=920001");
        }
        var party = successfulGet().get("respondent_account_party");
        assertThat(party.has("employment_details")).isEqualTo(employer);
        assertThat(party.has("third_party_details")).isEqualTo(thirdParty);
        assertConsultations(employer, thirdParty);
    }

    @ParameterizedTest
    @CsvSource({"false,0", "false,5", "true,0", "true,5"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void rejectsMultipleRespondentsAfterAuthorisation(boolean denied, int aliases) throws Exception {
        addAliases(aliases);
        // A second relationship is ambiguous even if it points to the same Party.
        jdbc.update("""
            INSERT INTO public.respondent_account_parties
                (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
            VALUES (920102,920001,920011,'Respondent')
            """);
        var request = request();
        if (denied) {
            request.with(authentication(DraftCasefileHttpFixture.token((short) 31001, SEARCH_AND_VIEW_ACCOUNTS)));
        }
        assertSafeFailure(request, denied ? 403 : 500);
        assertThat(capture.accountSelects()).hasSize(1);
        verifyNoInteractions(mapper, validator, consultationLogger);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void retiredCompoundRouteDoesNotReadTheAccount() throws Exception {
        mvc.perform(get("/respondent-accounts/920001/respondent-account-parties/920101")
            .with(authentication(token()))).andExpect(status().isNotFound());
        verifyNoInteractions(repository, mapper, validator, consultationLogger, logging);
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 5, 6})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void preservesSavedAliasesOrRejectsOverLimit(int count) throws Exception {
        addAliases(count);
        if (count == 6) {
            assertSafeFailure(request(), 500);
            verify(mapper).toResponse(any(), any());
            verify(validator).validate(any(RespondentAccountPartyResponse.class));
            verifyNoInteractions(consultationLogger);
            return;
        }
        var aliases = successfulGet().at("/respondent_account_party/individual_details/aliases");
        assertThat(aliases.size()).isEqualTo(count);
        for (int i = 0; i < count; i++) {
            assertThat(aliases.get(i).get("alias_id").asString()).isEqualTo(Long.toString(920201L + i));
            assertThat(aliases.get(i).get("sequence_number").asInt()).isEqualTo(i + 1);
        }
        assertThat(capture.accountSelects()).hasSize(1);
        assertConsultations(true, true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"disabled", "unavailable"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void featureFalseAndUnavailableAvoidAllAccountReads(String state) throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), eq(false)))
            .thenAnswer(invocation -> state.equals("unavailable") ? invocation.getArgument(2) : false);
        mvc.perform(request()).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.title").value("Feature Disabled"));
        verifyNoInteractions(repository, mapper, validator, consultationLogger, logging);
        assertThat(capture.accountSelects()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"text/plain", "application/problem+json"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void unsupportedAcceptReturnsSafeProblemBeforeAccountAccess(String accept) throws Exception {
        var response = mvc.perform(request().accept(accept))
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
            .andExpect(jsonPath("$.respondent_account_party").doesNotExist())
            .andReturn().getResponse();
        assertThat(response.getHeader("operation_id")).isNotBlank();
        assertThat(response.getContentAsString()).contains(response.getHeader("operation_id"));
        verifyNoInteractions(repository, mapper, validator, consultationLogger, logging);
        assertThat(capture.accountSelects()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"application/problem+json, application/json;q=0",
        "*/*;q=1, application/json;q=0", "application/json;q=0, */*;q=1",
        "*/*;q=1, application/*;q=0", "application/json;q=0"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void excludesJsonBeforeReadingOrLoggingPersonalData(String accept) throws Exception {
        mvc.perform(request().header("Accept", accept)).andExpect(status().isNotAcceptable())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.title").value("Not Acceptable"));
        verifyNoInteractions(repository, mapper, validator, consultationLogger, logging);
        assertThat(capture.accountSelects()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"*/*;q=0, application/json;q=1", "application/json;q=1, */*;q=0",
        "application/*;q=0, application/json;q=0.1", "application/json", "*/*"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void acceptsJsonAccordingToMostSpecificMediaRange(String accept) throws Exception {
        mvc.perform(request().header("Accept", accept)).andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.respondent_account_id").value("920001"));
        assertThat(capture.accountSelects()).hasSize(1);
        assertConsultations(true, true);
    }

    @ParameterizedTest
    @CsvSource({"unauthenticated,401", "permission,403", "other-bu,403", "missing-account,404",
        "missing-relationship,404", "other-account,404", "Applicant,404", "Central Authority,404", "accept,406",
        "database,503", "timeout,408", "mapping,500", "schema,500", "participant,500", "dangling,500",
        "wrong-type,500", "null-type,500", "organisation,500", "forenames,500", "reason,500", "email,500",
        "employer,500", "employer-reference-only,500", "third-country,500", "future-dob,500",
        "negative-version,500", "organisation-alias,500",
        "corrupt-denied,403", "missing-relationship-denied,403"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void rejectsInvalidDeniedAndFailedReadsSafely(String scenario, int expected, CapturedOutput output)
        throws Exception {
        var request = request();
        switch (scenario) {
            case "unauthenticated" -> request = get(PATH, 920001);
            case "permission" -> request = get(PATH, 920001)
                .with(authentication(DraftCasefileHttpFixture.token((short) 31002)));
            case "other-bu" -> request = get(PATH, 920001)
                .with(authentication(DraftCasefileHttpFixture.token((short) 31001, SEARCH_AND_VIEW_ACCOUNTS)));
            case "missing-account" -> request = get(PATH, 929999).with(authentication(token()));
            case "missing-relationship", "missing-relationship-denied" -> {
                jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id=920101");
                if (scenario.endsWith("denied")) {
                    request = get(PATH, 920001)
                        .with(authentication(DraftCasefileHttpFixture.token((short) 31001, SEARCH_AND_VIEW_ACCOUNTS)));
                }
            }
            case "other-account" -> jdbc.update("UPDATE public.respondent_account_parties "
                + "SET respondent_account_id=920002 WHERE respondent_account_party_id=920101");
            case "Applicant", "Central Authority" -> jdbc.update("UPDATE public.respondent_account_parties "
                + "SET association_type=CAST(? AS public.t_association_type_enum) "
                + "WHERE respondent_account_party_id=920101",
                scenario);
            case "accept" -> request.accept(MediaType.APPLICATION_PROBLEM_JSON);
            case "database" -> doThrow(new DataAccessResourceFailureException(PRIVATE)).when(repository)
                .findParty(920001L);
            case "timeout" -> doThrow(new QueryTimeoutException(PRIVATE)).when(repository).findParty(920001L);
            case "mapping" -> doThrow(new IllegalStateException(PRIVATE)).when(mapper).toResponse(any(), any());
            case "schema" -> doReturn(new RespondentAccountPartyResponse()).when(mapper).toResponse(any(), any());
            case "participant" -> doThrow(new IllegalStateException(PRIVATE)).when(consultationLogger)
                .logConsultation(any(), any(), any(RespondentAccountPartyResponse.class), any(), any());
            case "dangling" -> jdbc.update("UPDATE public.respondent_account_parties "
                + "SET associated_account_id=929999 WHERE respondent_account_party_id=920101");
            case "wrong-type", "corrupt-denied" -> {
                jdbc.update("UPDATE public.parties SET account_type='Minor Creditor' WHERE party_id=920011");
                if (scenario.equals("corrupt-denied")) {
                    request = get(PATH, 920001)
                        .with(authentication(DraftCasefileHttpFixture.token((short) 31001, SEARCH_AND_VIEW_ACCOUNTS)));
                }
            }
            case "null-type" -> jdbc.update("UPDATE public.parties SET account_type=NULL WHERE party_id=920011");
            case "organisation" -> jdbc.update("UPDATE public.parties SET organisation=true WHERE party_id=920011");
            case "forenames" -> jdbc.update("UPDATE public.parties SET forenames=NULL WHERE party_id=920011");
            case "reason" -> jdbc.update("UPDATE public.parties SET restriction_reason=NULL WHERE party_id=920011");
            case "email" -> jdbc.update("UPDATE public.parties SET email_1=? WHERE party_id=920011", PRIVATE);
            case "employer" -> jdbc.update("UPDATE public.debtor_detail SET employer_name=NULL "
                + "WHERE debtor_detail_id=920301");
            case "employer-reference-only" -> jdbc.update("""
                UPDATE public.debtor_detail SET employer_name=NULL, employer_address_line_1=NULL,
                    employer_address_line_2=NULL, employer_address_line_3=NULL, employer_address_line_4=NULL,
                    employer_address_line_5=NULL, employer_postcode=NULL, employer_country_id=NULL,
                    employee_reference=?, employer_email=NULL, employer_telephone=NULL WHERE debtor_detail_id=920301
                """, PRIVATE);
            case "third-country" -> jdbc.update("UPDATE public.third_party_contact SET country=929999 "
                + "WHERE third_party_contact_id=920401");
            case "future-dob" -> jdbc.update("UPDATE public.parties SET birth_date=DATE '2026-03-02' "
                + "WHERE party_id=920011");
            case "negative-version" -> jdbc.update("UPDATE public.respondent_accounts SET version_number=-1 "
                + "WHERE respondent_account_id=920001");
            case "organisation-alias" -> jdbc.update("""
                INSERT INTO public.aliases (alias_id,party_id,sequence_number,organisation_name)
                VALUES (920201,920011,1,'Synthetic Organisation')
                """);
            default -> throw new IllegalArgumentException("Unexpected scenario");
        }
        final int start = output.getAll().length();
        assertSafeFailure(request, expected);
        assertThat(output.getAll().substring(start)).doesNotContain(PRIVATE, "Synthetic Address", "2000-03-01");
        if (List.of("unauthenticated", "accept").contains(scenario)) {
            verifyNoInteractions(repository, mapper, validator, consultationLogger);
            assertThat(capture.accountSelects()).isEmpty();
        }
        if (List.of("permission", "other-bu", "corrupt-denied", "missing-relationship-denied",
            "future-dob").contains(scenario)) {
            verifyNoInteractions(mapper, validator, consultationLogger);
        }
        if (List.of("forenames", "reason", "email", "employer", "employer-reference-only",
            "third-country", "negative-version").contains(scenario)) {
            // Stored field problems now fail at the response-schema boundary, before any Consultation.
            verify(mapper).toResponse(any(), any());
            verify(validator).validate(any(RespondentAccountPartyResponse.class));
            verifyNoInteractions(consultationLogger);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"bad", "0", "-1", "9223372036854775808"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void validatesPositiveInt64AccountIdentifier(String account) throws Exception {
        assertSafeFailure(get(PATH, account).with(authentication(token())), 400);
        verifyNoInteractions(repository, mapper, validator, consultationLogger);
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"7\"", "W/\"7\""})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void matchingConditionalGetReturnsNoDataOrConsultation(String etag) throws Exception {
        mvc.perform(request().header("If-None-Match", etag)).andExpect(status().isNotModified())
            .andExpect(header().string("ETag", "\"7\"")).andExpect(content().string(""));
        verify(validator).validate(any(RespondentAccountPartyResponse.class));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void headReturnsNoPersonalDataOrConsultation() throws Exception {
        // MockMvc records the servlet entity; Tomcat's HTTP connector suppresses HEAD body bytes on the wire.
        mvc.perform(head(PATH, 920001).with(authentication(token()))).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"7\""));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void differentConditionalVersionReturnsAndLogsFreshBody() throws Exception {
        mvc.perform(request().header("If-None-Match", "\"6\"")).andExpect(status().isOk())
            .andExpect(jsonPath("$.respondent_account_party.individual_details.age").value("26"));
        assertConsultations(true, true);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void wildcardConditionalGetRetainsFrameworkBodyAndConsultationBehavior() throws Exception {
        // Spring 7.0.10 only treats wildcard ETags specially for unsafe methods.
        mvc.perform(request().header("If-None-Match", "*")).andExpect(status().isOk())
            .andExpect(jsonPath("$.respondent_account_party.individual_details.age").value("26"));
        assertConsultations(true, true);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void matchingConditionalVersionCannotBypassRequiredDataValidation() throws Exception {
        jdbc.update("UPDATE public.parties SET forenames=NULL WHERE party_id=920011");
        assertSafeFailure(request().header("If-None-Match", "\"7\""), 500);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void realReadPublishesOnlyAfterSuccessfulCommit(boolean rollback) {
        // Exercise a direct service call without the test framework's synthetic HTTP request.
        var requestAttributes = RequestContextHolder.getRequestAttributes();
        RequestContextHolder.resetRequestAttributes();
        SecurityContextHolder.getContext().setAuthentication(token());
        try {
            var transaction = new TransactionTemplate(transactions);
            transaction.setReadOnly(true);
            transaction.executeWithoutResult(status -> {
                assertThat(service.getParty(920001L).version()).isEqualTo(7L);
                assertThat(capture.accountSelects()).hasSize(1);
                verifyNoInteractions(logging);
                if (rollback) {
                    status.setRollbackOnly();
                }
            });
            if (rollback) {
                verifyNoInteractions(logging);
            } else {
                verify(logging, times(3)).personalDataAccessLogAsync(any());
            }
        } finally {
            SecurityContextHolder.clearContext();
            RequestContextHolder.setRequestAttributes(requestAttributes);
        }
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void outsideTransactionEventDoesNotPublish() {
        events.publishEvent(new RespondentAccountPersonalDataEvent(123L, "192.0.2.1", NOW, "synthetic-operation-id",
            Map.of(ParticipantCategory.RESPONDENT, List.of(920011L))));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @CsvSource({"Respondent,false", "Respondent,true", "Third Party,false", "Third Party,true",
        "Employer,false", "Employer,true"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void publisherFailurePreservesBodyAndAttemptsAllGroups(String failingGroup, boolean throwsException)
        throws Exception {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(invocation -> {
            PersonalDataProcessingLogDetails value = invocation.getArgument(0);
            if (value.getBusinessIdentifier().equals("View Account Details - " + failingGroup)) {
                if (throwsException) {
                    throw new IllegalStateException(PRIVATE);
                }
                return false;
            }
            return true;
        });
        Logger logger = (Logger) LoggerFactory.getLogger(RespondentAccountPersonalDataLoggingListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            successfulGet();
            assertConsultations(true, true);
            verify(repository).findParty(920001L);
            assertThat(capture.accountSelects()).hasSize(1);
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getFormattedMessage()).contains("operation=View Account Details - " + failingGroup)
                    .contains("operation_id=").doesNotContain(PRIVATE, "Synthetic Address", "2000-03-01");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void usesUtcDateEvenWhenClockZoneDiffers() throws Exception {
        when(clock.getZone()).thenReturn(ZoneId.of("America/Los_Angeles"));
        assertThat(successfulGet().at("/respondent_account_party/individual_details/age").asString()).isEqualTo("26");
        verify(clock).instant();
        assertConsultations(true, true);
    }

    @ParameterizedTest
    @ValueSource(strings = {"inactive-country", "other-information-only", "unrestricted", "no-dob", "no-contact"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void preservesHistoricalAndOptionalDataSemantics(String scenario) throws Exception {
        switch (scenario) {
            case "inactive-country" -> jdbc.update("UPDATE public.countries SET active=false "
                + "WHERE country_id IN (920021,920022,920023)");
            case "other-information-only" -> jdbc.update("""
                UPDATE public.debtor_detail SET employer_name=NULL, employer_address_line_1=NULL,
                    employer_address_line_2=NULL, employer_address_line_3=NULL, employer_address_line_4=NULL,
                    employer_address_line_5=NULL, employer_postcode=NULL, employer_country_id=NULL,
                    employee_reference=NULL, employer_email=NULL, employer_telephone=NULL WHERE debtor_detail_id=920301
                """);
            case "unrestricted" -> jdbc.update("UPDATE public.parties SET restrict_personal_information=false "
                + "WHERE party_id=920011");
            case "no-dob" -> jdbc.update("UPDATE public.parties SET birth_date=NULL WHERE party_id=920011");
            case "no-contact" -> jdbc.update("UPDATE public.parties SET email_1=NULL,email_2=NULL,"
                + "main_telephone_number=NULL,other_telephone_number=NULL WHERE party_id=920011");
            default -> throw new IllegalArgumentException("Unexpected scenario");
        }
        var party = successfulGet().get("respondent_account_party");
        switch (scenario) {
            case "inactive-country" -> {
                assertThat(party.at("/address_details/country_name").asString()).isEqualTo("Synthetic Country");
                assertThat(party.at("/employment_details/employer_address/country_name").asString())
                    .isEqualTo("Synthetic Work Country");
                assertThat(party.at("/third_party_details/address/country_name").asString())
                    .isEqualTo("Synthetic Contact Country");
            }
            case "other-information-only" -> {
                assertThat(party.has("employment_details")).isFalse();
                assertThat(party.at("/individual_details/other_personal_information").asString())
                    .isEqualTo("Synthetic other information");
            }
            case "unrestricted" ->
                assertThat(party.at("/individual_details/restriction_reason").isMissingNode()).isTrue();
            case "no-dob" -> {
                assertThat(party.at("/individual_details/date_of_birth").isMissingNode()).isTrue();
                assertThat(party.at("/individual_details/age").isMissingNode()).isTrue();
            }
            case "no-contact" -> assertThat(party.has("contact_details")).isFalse();
            default -> throw new IllegalArgumentException("Unexpected scenario");
        }
        assertThat(party.toString()).doesNotContain("SYNTHETIC_OLD_PHONE");
        assertConsultations(!scenario.equals("other-information-only"), true);
    }

    @ParameterizedTest
    @CsvSource({"email_1,primary_email_address", "email_2,secondary_email_address",
        "main_telephone_number,main_telephone_number", "other_telephone_number,other_telephone_number"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void returnsEachIndependentlyStoredContactField(String column, String field) throws Exception {
        jdbc.update("UPDATE public.parties SET email_1=NULL,email_2=NULL,main_telephone_number=NULL,"
            + "other_telephone_number=NULL WHERE party_id=920011");
        // Column names come only from this test's fixed parameter source.
        String value = column.startsWith("email") ? "synthetic@example.com" : "01632 960001";
        jdbc.update("UPDATE public.parties SET " + column + "=? WHERE party_id=920011", value);
        var contact = successfulGet().at("/respondent_account_party/contact_details");
        assertThat(contact.size()).isEqualTo(1);
        assertThat(contact.get(field).asString()).isEqualTo(value);
        assertThat(contact.toString()).doesNotContain("SYNTHETIC_OLD_PHONE");
        assertConsultations(true, true);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void preservesLargeIdentitiesAndAliases() throws Exception {
        jdbc.update("""
            INSERT INTO public.parties (party_id,organisation,forenames,surname,birth_date,address_line_1,
                country_id,restrict_personal_information,account_type)
            VALUES (9007199254740995,false,'Synthetic','Large',DATE '2000-03-01','Synthetic Address',
            920021,false,'Respondent')
            """);
        jdbc.update("""
            INSERT INTO public.respondent_accounts (respondent_account_id,business_unit_id,
            account_number,application_id,
                account_balance,orders_balance,orders_amount,payment_period,total_arrears,account_status,
                last_movement_date,
                date_arrears_last_updated,allow_cheques,cheque_clearance_period,
                credit_trans_clearance_period,casefile_type,
                interest_flag,indexation,payment_arrangement,version_number)
            SELECT 9007199254740993,business_unit_id,'SYNTHETIC-LARGE',application_id,account_balance,orders_balance,
                orders_amount,payment_period,total_arrears,account_status,last_movement_date,date_arrears_last_updated,
                allow_cheques,cheque_clearance_period,credit_trans_clearance_period,casefile_type,
                interest_flag,indexation,
                payment_arrangement,version_number FROM public.respondent_accounts WHERE respondent_account_id=920001
            """);
        jdbc.update("""
            UPDATE public.respondent_account_parties SET respondent_account_party_id=9007199254740994,
                respondent_account_id=9007199254740993,associated_account_id=9007199254740995
            WHERE respondent_account_party_id=920101
            """);
        jdbc.update("""
            INSERT INTO public.aliases (alias_id,party_id,sequence_number,forenames,surname)
            VALUES (9007199254740996,9007199254740995,5,'Synthetic','Large Alias')
            """);
        mvc.perform(get(PATH, 9007199254740993L).with(authentication(token())))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.respondent_account_id").value("9007199254740993"))
            .andExpect(jsonPath("$.respondent_account_party.respondent_account_party_id").value("9007199254740994"))
            .andExpect(jsonPath("$.respondent_account_party.party_id").value("9007199254740995"))
            .andExpect(jsonPath("$.respondent_account_party.individual_details.aliases[0].alias_id")
                .value("9007199254740996"))
            .andExpect(jsonPath("$.respondent_account_party.individual_details.aliases[0].sequence_number").value(5));
        var logs = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(logs.capture());
        assertThat(logs.getValue().getIndividuals().getFirst().getIdentifier()).isEqualTo("9007199254740995");
        assertThat(capture.accountSelects()).hasSize(1);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void sameNumericIdsFromDifferentTablesAreNotDeduplicated() throws Exception {
        jdbc.update("""
            INSERT INTO public.debtor_detail (debtor_detail_id,employer_name,employer_address_line_1,
            employer_country_id)
            VALUES (920011,'Synthetic Employer','Synthetic Work',920022)
            """);
        jdbc.update("""
            INSERT INTO public.third_party_contact
                (third_party_contact_id,name_organisation,relationship,address_line_1,country)
            VALUES (920011,'Synthetic Contact','Synthetic relation','Synthetic Contact Address',920023)
            """);
        jdbc.update("UPDATE public.respondent_accounts SET debtor_detail_id=920011,third_party_contact_id=920011 "
            + "WHERE respondent_account_id=920001");
        successfulGet();
        var logs = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(3)).personalDataAccessLogAsync(logs.capture());
        assertThat(logs.getAllValues()).extracting(value -> value.getIndividuals().getFirst().getIdentifier())
            .containsExactly("920011", "920011", "920011");
        assertThat(logs.getAllValues()).extracting(value -> value.getIndividuals().getFirst().getType().getType())
            .containsExactly("RM_PARTY_ID", "RM_THIRD_PARTY_CONTACT_ID", "RM_DEBTOR_DETAIL_ID");
    }

    private void assertSafeFailure(MockHttpServletRequestBuilder request, int expected) throws Exception {
        String body = mvc.perform(request).andExpect(status().is(expected))
            .andExpect(header().doesNotExist("ETag")).andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain(PRIVATE, "Synthetic", "primary@example.com", "2000-03-01");
        verifyNoInteractions(logging);
    }

    private MockHttpServletRequestBuilder request() {
        return get(PATH, 920001).with(authentication(token())).header("X-User-IP", "192.0.2.1");
    }

    private JsonNode successfulGet() throws Exception {
        var result = mvc.perform(request()).andExpect(status().isOk())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(header().string("ETag", "\"7\"")).andExpect(jsonPath("$.version_number").value("7"))
            .andReturn().getResponse();
        return JSON.readTree(result.getContentAsString());
    }

    private static uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken token() {
        return DraftCasefileHttpFixture.token((short) 31002, SEARCH_AND_VIEW_ACCOUNTS);
    }

    private static void assertAddress(JsonNode address, String prefix, String postcode,
                                      String countryId, String country) {
        for (int i = 1; i <= 5; i++) {
            assertThat(address.get("address_line_" + i).asString()).isEqualTo(prefix + i);
        }
        assertThat(address.get("postcode").asString()).isEqualTo(postcode);
        assertThat(address.get("country_id").asString()).isEqualTo(countryId);
        assertThat(address.get("country_name").asString()).isEqualTo(country);
    }

    private void addAliases(int count) {
        for (int i = count - 1; i >= 0; i--) {
            jdbc.update("INSERT INTO public.aliases (alias_id,party_id,sequence_number,forenames,surname) "
                + "VALUES (?,920011,?,'Synthetic','Alias')", 920201L + i, Math.min(5, i + 1));
        }
    }

    private void assertConsultations(boolean employer, boolean thirdParty) {
        List<String> names = new ArrayList<>(List.of("View Account Details - Respondent"));
        List<String> ids = new ArrayList<>(List.of("920011"));
        List<String> types = new ArrayList<>(List.of("RM_PARTY_ID"));
        if (thirdParty) {
            names.add("View Account Details - Third Party");
            ids.add("920401");
            types.add("RM_THIRD_PARTY_CONTACT_ID");
        }
        if (employer) {
            names.add("View Account Details - Employer");
            ids.add("920301");
            types.add("RM_DEBTOR_DETAIL_ID");
        }
        var entries = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(names.size())).personalDataAccessLogAsync(entries.capture());
        assertThat(entries.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactlyElementsOf(names);
        for (int i = 0; i < names.size(); i++) {
            var entry = entries.getAllValues().get(i);
            assertThat(entry.getIndividuals()).hasSize(1);
            assertThat(entry.getIndividuals().getFirst().getIdentifier()).isEqualTo(ids.get(i));
            assertThat(entry.getIndividuals().getFirst().getType().getType()).isEqualTo(types.get(i));
            assertThat(entry.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
            assertThat(entry.getCreatedBy().getIdentifier()).isEqualTo("123");
            assertThat(entry.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(entry.getCreatedAt()).isEqualTo(NOW.atOffset(ZoneOffset.UTC));
            assertThat(entry.getIpAddress()).isEqualTo("192.0.2.1");
        }
    }
}
