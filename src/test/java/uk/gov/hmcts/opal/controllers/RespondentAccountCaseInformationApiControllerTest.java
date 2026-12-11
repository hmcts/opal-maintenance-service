package uk.gov.hmcts.opal.controllers;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.read.ListAppender;
import jakarta.persistence.EntityManagerFactory;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.PersistenceException;
import org.hibernate.exception.JDBCConnectionException;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.slf4j.LoggerFactory;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.JpaSystemException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionInterceptor;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.test.web.servlet.MockMvc;
import uk.gov.hmcts.opal.common.controllers.advice.OpalGlobalExceptionHandler;
import uk.gov.hmcts.opal.controllers.advice.MaintenanceGlobalExceptionHandler;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.RespondentAccountAuditException;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateRequest;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationRepository;
import uk.gov.hmcts.opal.service.RespondentAccountAuthorityUpdater;
import uk.gov.hmcts.opal.service.RespondentAccountCaseInformationService;
import uk.gov.hmcts.opal.service.RespondentAccountCaseTypeUpdater;
import uk.gov.hmcts.opal.service.RespondentAccountCommentUpdater;
import uk.gov.hmcts.opal.service.RespondentAccountPartyReplacementService;
import uk.gov.hmcts.opal.service.RespondentAccountService;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import java.sql.SQLException;
import java.sql.SQLNonTransientConnectionException;
import java.sql.SQLTransientConnectionException;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class RespondentAccountCaseInformationApiControllerTest {
    private static final String PRIVATE = "PRIVATE_CASE_INFORMATION_SENTINEL";
    @Mock
    private RespondentAccountCaseInformationService service;
    @Mock
    private RespondentAccountService reads;
    private RespondentAccountApiController controller;
    private final RespondentAccountUpdateRequest request = new RespondentAccountUpdateRequest().accountComment("");

    @BeforeEach
    void prepare() {
        controller = new RespondentAccountApiController(reads,
            mock(RespondentAccountPartyReplacementService.class), service);
    }

    @Test
    void returnsTheSavedBodyWithTheMatchingQuotedVersion() {
        var saved = new RespondentAccountUpdateResponse().respondentAccountId("930001")
            .versionNumber("8").accountComment("");
        when(service.update(930001L, "\"7\"", request)).thenReturn(new VersionedResponse<>(saved, 8));
        var response = controller.updateRespondentAccount(930001L, "\"7\"", request);
        assertThat(response.getHeaders().getETag()).isEqualTo("\"8\"");
        assertThat(response.getBody()).isSameAs(saved);
    }

    @ParameterizedTest
    @MethodSource("persistenceFailures")
    void returnsSafeHttpFailuresFromTheTransactionProxy(
        RuntimeException failure, int expectedStatus, CapturedOutput output
    ) throws Exception {
        when(service.update(930001L, "\"7\"", request)).thenThrow(failure);
        var result = mvc(controller).perform(patch("/respondent-accounts/930001")
                .header("If-Match", "\"7\"").contentType(APPLICATION_JSON).content("{\"account_comment\":\"\"}"))
            .andExpect(status().is(expectedStatus))
            .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON)).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PRIVATE);
        assertThat(output.getAll()).doesNotContain(PRIVATE);
    }

    private static Stream<Arguments> persistenceFailures() {
        return Stream.of(
            Arguments.of(new QueryTimeoutException(PRIVATE), 408),
            Arguments.of(new DataAccessResourceFailureException(PRIVATE), 503),
            Arguments.of(new CannotCreateTransactionException(PRIVATE,
                new DataAccessResourceFailureException(PRIVATE)), 503),
            Arguments.of(new CannotCreateTransactionException(PRIVATE,
                new SQLTransientConnectionException(PRIVATE)), 503),
            Arguments.of(new CannotCreateTransactionException(PRIVATE,
                new SQLNonTransientConnectionException(PRIVATE)), 503),
            Arguments.of(new CannotCreateTransactionException(PRIVATE,
                new PersistenceException(PRIVATE)), 500),
            Arguments.of(new ObjectOptimisticLockingFailureException(PRIVATE, new IllegalStateException(PRIVATE)),
                409));
    }

    @ParameterizedTest
    @MethodSource("sensitivePersistenceFailures")
    void persistenceDiagnosticsStayPrivateWithoutChangingSharedProblemMetadata(
        String category, String sqlState, boolean retriable
    ) throws Exception {
        var updater = mock(RespondentAccountCommentUpdater.class);
        var repository = mock(RespondentAccountCaseInformationRepository.class);
        var routingService = new RespondentAccountCaseInformationService(mock(RespondentAccountCaseTypeUpdater.class),
            updater, mock(RespondentAccountAuthorityUpdater.class), repository, new IfMatchValidator());
        var target = new RespondentAccountApiController(reads,
            mock(RespondentAccountPartyReplacementService.class), routingService);
        var privateRequest = new RespondentAccountUpdateRequest().accountComment(PRIVATE);
        var privateCause = new SQLException(PRIVATE, sqlState);
        RuntimeException failure = switch (category) {
            case "jdbc" -> new GenericJDBCException(PRIVATE, privateCause, PRIVATE);
            case "jpa" -> new JpaSystemException(new PersistenceException(PRIVATE, privateCause));
            default -> new TransactionSystemException(PRIVATE, privateCause);
        };
        when(updater.update(930001L, "\"7\"", privateRequest)).thenThrow(failure);
        String problemType = switch (category) {
            case "jdbc" -> "servlet-error";
            case "jpa" -> "jpa-system-error";
            default -> "transaction-error";
        };

        // The shared handler uses this logger topic; capture before its asynchronous console delivery.
        Logger logger = (Logger) LoggerFactory.getLogger("opal.OpalGlobalExceptionHandler");
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            var result = mvc(target).perform(patch("/respondent-accounts/930001")
                    .header("If-Match", "\"7\"").contentType(APPLICATION_JSON)
                    .content("{\"account_comment\":\"" + PRIVATE + "\"}"))
                .andExpect(status().isInternalServerError())
                .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/" + problemType))
                .andExpect(jsonPath("$.retriable").value(retriable))
                .andExpect(jsonPath("$.operation_id").isNotEmpty()).andReturn();

            assertThat(result.getResponse().getContentAsString()).doesNotContain(PRIVATE);
            // Shared versions carry SQLSTATE in either a warning or a sanitised exception cause.
            var diagnostics = appender.list.stream()
                .map(entry -> entry.getFormattedMessage() + (entry.getThrowableProxy() == null
                    ? "" : ThrowableProxyUtil.asString(entry.getThrowableProxy())))
                .toList();
            assertThat(diagnostics).allSatisfy(message -> assertThat(message).doesNotContain(PRIVATE));
            assertThat(String.join("\n", diagnostics)).containsAnyOf("SQLSTATE: " + sqlState, "sql_state=" + sqlState);
            assertThat(appender.list).filteredOn(entry -> entry.getLevel() == Level.ERROR).singleElement();
            verify(updater).update(930001L, "\"7\"", privateRequest);
            verifyNoInteractions(repository);
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private static Stream<Arguments> sensitivePersistenceFailures() {
        return Stream.of(Arguments.of("jdbc", "P0001", false), Arguments.of("jdbc", "40001", false),
            Arguments.of("jpa", "P0001", false), Arguments.of("jpa", "40001", true),
            Arguments.of("transaction", "P0001", false), Arguments.of("transaction", "40001", true));
    }

    @Test
    void returnsIntegrityConflictWithoutExposingTheSubmittedComment(CapturedOutput output) throws Exception {
        var conflictingRequest = new RespondentAccountUpdateRequest().accountComment(PRIVATE);
        when(service.update(930001L, "\"7\"", conflictingRequest))
            .thenThrow(new DataIntegrityViolationException("Account constraint violation"));

        // Non-sensitive diagnostics may be logged; the submitted comment must remain private.
        var result = mvc(controller).perform(patch("/respondent-accounts/930001")
                .header("If-Match", "\"7\"").contentType(APPLICATION_JSON)
                .content("{\"account_comment\":\"" + PRIVATE + "\"}"))
            .andExpect(status().isConflict())
            .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(409))
            .andExpect(jsonPath("$.detail").isNotEmpty())
            .andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andExpect(jsonPath("$.stackTrace").doesNotExist())
            .andExpect(jsonPath("$.stack_trace").doesNotExist())
            .andReturn();

        assertThat(result.getResponse().getContentAsString())
            .doesNotContain(PRIVATE, "DataIntegrityViolationException", "\\tat ");
        assertThat(output.getAll()).doesNotContain(PRIVATE);
    }

    @Test
    void returnsTransactionFailureWithoutExposingTheSubmittedComment(CapturedOutput output) throws Exception {
        var failedRequest = new RespondentAccountUpdateRequest().accountComment(PRIVATE);
        when(service.update(930001L, "\"7\"", failedRequest))
            .thenThrow(new TransactionSystemException("Account transaction failed"));

        // Keep technical diagnostics separate from the submitted comment and the public error response.
        var result = mvc(controller).perform(patch("/respondent-accounts/930001")
                .header("If-Match", "\"7\"").contentType(APPLICATION_JSON)
                .content("{\"account_comment\":\"" + PRIVATE + "\"}"))
            .andExpect(status().isInternalServerError())
            .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.detail").isNotEmpty())
            .andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andExpect(jsonPath("$.stackTrace").doesNotExist())
            .andExpect(jsonPath("$.stack_trace").doesNotExist())
            .andReturn();

        assertThat(result.getResponse().getContentAsString())
            .doesNotContain(PRIVATE, "TransactionSystemException", "\\tat ");
        assertThat(output.getAll()).doesNotContain(PRIVATE);
    }

    @Test
    void returnsNotFoundProblemWithoutAStackTraceOrTheSubmittedComment(CapturedOutput output) throws Exception {
        var missingAccountRequest = new RespondentAccountUpdateRequest().accountComment(PRIVATE);
        when(service.update(930001L, "\"7\"", missingAccountRequest))
            .thenThrow(new EntityNotFoundException("Respondent account case information not found"));

        // CEP4 permits useful public detail; the incoming comment must not become part of the error.
        var result = mvc(controller).perform(patch("/respondent-accounts/930001")
                .header("If-Match", "\"7\"").contentType(APPLICATION_JSON)
                .content("{\"account_comment\":\"" + PRIVATE + "\"}"))
            .andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").isNotEmpty())
            .andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andExpect(jsonPath("$.stackTrace").doesNotExist())
            .andExpect(jsonPath("$.stack_trace").doesNotExist())
            .andReturn();

        assertThat(result.getResponse().getContentAsString())
            .doesNotContain(PRIVATE, "EntityNotFoundException", "\\tat ");
        assertThat(output.getAll()).doesNotContain(PRIVATE);
    }

    @Test
    void returnsServerErrorForAnAuditFailure(CapturedOutput output) throws Exception {
        var failedRequest = new RespondentAccountUpdateRequest().accountComment(PRIVATE);
        when(service.update(930001L, "\"7\"", failedRequest))
            .thenThrow(new RespondentAccountAuditException("Audit failed"));

        // A generic audit failure does not establish that another writer committed a newer account version.
        var result = mvc(controller).perform(patch("/respondent-accounts/930001")
                .header("If-Match", "\"7\"").contentType(APPLICATION_JSON)
                .content("{\"account_comment\":\"" + PRIVATE + "\"}"))
            .andExpect(status().isInternalServerError())
            .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON))
            .andExpect(jsonPath("$.status").value(500))
            .andExpect(jsonPath("$.detail").isNotEmpty())
            .andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andExpect(jsonPath("$.stackTrace").doesNotExist())
            .andExpect(jsonPath("$.stack_trace").doesNotExist())
            .andReturn();

        assertThat(result.getResponse().getContentAsString())
            .doesNotContain(PRIVATE, "RespondentAccountAuditException", "\\tat ");
        assertThat(output.getAll()).doesNotContain(PRIVATE);
    }

    @Test
    void bindingFailuresNeverLogOrReturnTheRejectedComment(CapturedOutput output) throws Exception {
        // Exercise MVC's binding fallback independently of the earlier raw-schema validation layer.
        var mvc = mvc(controller);
        var result = mvc.perform(patch("/respondent-accounts/930001")
                .header("If-Match", "\"7\"").contentType(APPLICATION_JSON)
                .content("{\"account_comment\":\"" + PRIVATE + "A".repeat(1000) + "\"}"))
            .andExpect(status().isBadRequest()).andReturn();

        assertThat(output.getAll()).doesNotContain(PRIVATE);
        assertThat(result.getResponse().getContentType()).isEqualTo(APPLICATION_PROBLEM_JSON.toString());
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PRIVATE);
        verifyNoInteractions(service);
    }

    @Test
    void connectionFailureBeforeUpdaterEntryReturnsSafe503(CapturedOutput output) throws Exception {
        var factory = mock(EntityManagerFactory.class);
        when(factory.createEntityManager()).thenThrow(new PersistenceException(PRIVATE,
            new JDBCConnectionException(PRIVATE, new SQLException(PRIVATE, "08001"))));
        var interceptor = new TransactionInterceptor();
        interceptor.setTransactionManager(new JpaTransactionManager(factory));
        interceptor.setTransactionAttributeSource(new AnnotationTransactionAttributeSource());
        interceptor.afterPropertiesSet();
        var updater = mock(RespondentAccountCommentUpdater.class);
        var proxy = new ProxyFactory(updater);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice(interceptor);
        var routingService = new RespondentAccountCaseInformationService(
            mock(RespondentAccountCaseTypeUpdater.class), (RespondentAccountCommentUpdater) proxy.getProxy(),
            mock(RespondentAccountAuthorityUpdater.class), mock(RespondentAccountCaseInformationRepository.class),
            new IfMatchValidator());
        var proxiedController = new RespondentAccountApiController(mock(RespondentAccountService.class),
            mock(RespondentAccountPartyReplacementService.class),
            routingService);
        var mvc = mvc(proxiedController);

        var result = mvc.perform(patch("/respondent-accounts/930001")
                .header("If-Match", "\"7\"").contentType(APPLICATION_JSON).content("{\"account_comment\":\"\"}"))
            .andExpect(status().isServiceUnavailable())
            .andExpect(content().contentTypeCompatibleWith(APPLICATION_PROBLEM_JSON)).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain(PRIVATE);
        assertThat(output.getAll()).doesNotContain(PRIVATE);
        verifyNoInteractions(updater);
    }

    @Test
    void partyReadsKeepTheirExistingErrorHandling() throws Exception {
        when(reads.getParty(930001L)).thenThrow(new RespondentAccountAuditException("Audit failed"));
        mvc(controller).perform(get("/respondent-accounts/930001/respondent-account-party"))
            .andExpect(status().isInternalServerError());
        verifyNoInteractions(service);
    }

    private MockMvc mvc(RespondentAccountApiController target) {
        return MockMvcBuilders.standaloneSetup(target).setControllerAdvice(
            new MaintenanceGlobalExceptionHandler(), new OpalGlobalExceptionHandler()).build();
    }
}
