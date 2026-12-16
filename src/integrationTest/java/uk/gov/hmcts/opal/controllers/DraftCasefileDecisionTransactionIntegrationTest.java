package uk.gov.hmcts.opal.controllers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.service.DraftCasefileService;
import uk.gov.hmcts.opal.mapper.DraftCasefileGetMapper;
import uk.gov.hmcts.opal.generated.model.DraftCasefileUpdateRequest;
import uk.gov.hmcts.opal.generated.model.DraftCasefileUpdateRequest.CasefileStatusEnum;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.DraftCasefileRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;

import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_METHOD;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.CHECK_VALIDATE_DRAFT_CASEFILES;
import uk.gov.hmcts.opal.service.messaging.DraftCasefileQueuePublisher;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false",
    "logging.level.opal.DraftCasefileApiController=DEBUG", "logging.level.opal.DraftCasefileService=DEBUG",
    "opal.openapi.max-request-body-bytes=4096"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql("/draft-casefile/reference-fixtures.sql")
@Sql(scripts = "/draft-casefile/reference-cleanup.sql", executionPhase = AFTER_TEST_METHOD)
class DraftCasefileDecisionTransactionIntegrationTest extends BaseIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String PRIVATE = "SYNTHETIC_PRIVATE_REPLACE_VALUE";
    private static final Instant NOW = Instant.parse("2026-10-09T10:00:00.123456789Z");
    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbc;
    @MockitoSpyBean
    private DraftCasefileRepository repository;
    @Autowired
    private DraftCasefileService service;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @MockitoSpyBean
    private DraftCasefileGetMapper getMapper;
    @MockitoBean
    private Clock clock;
    @MockitoBean
    private DraftCasefileQueuePublisher publisher;
    @MockitoBean
    private LoggingService logging;

    @BeforeEach
    void setUp() {
        when(clock.instant()).thenReturn(NOW);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @Test
    @JiraStory("PO-10631")
    @JiraEpic("PO-10817")
    void onlyOneOfTwoCheckersCanCommitAndPublishTheSameVersion() throws Exception {
        final long id = submittedDraft();
        var request = new DraftCasefileUpdateRequest().businessUnitId((short) 1)
            .casefileStatus(CasefileStatusEnum.PUBLISHING_PENDING);
        CountDownLatch reads = new CountDownLatch(2);
        AtomicInteger intercepted = new AtomicInteger();
        doAnswer(invocation -> {
            Object result = mockingDetails(repository).getMockCreationSettings()
                .getDefaultAnswer().answer(invocation);
            if (intercepted.incrementAndGet() <= 2) {
                reads.countDown();
                assertThat(reads.await(10, TimeUnit.SECONDS)).isTrue();
            }
            return result;
        }).when(repository).findById(id);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            Callable<RuntimeException> writer = () -> {
                authenticateChecker();
                try {
                    service.updateDraftCasefile(id, request, "\"4\"");
                    return null;
                } catch (RuntimeException exception) {
                    return exception;
                } finally {
                    clearChecker();
                }
            };
            var first = executor.submit(writer);
            var second = executor.submit(writer);
            RuntimeException firstResult = first.get(20, TimeUnit.SECONDS);
            RuntimeException secondResult = second.get(20, TimeUnit.SECONDS);
            assertThat(java.util.Arrays.asList(firstResult, secondResult))
                .filteredOn(value -> value == null).hasSize(1);
            assertThat(firstResult == null ? secondResult : firstResult)
                .isInstanceOf(org.springframework.orm.ObjectOptimisticLockingFailureException.class);
        } finally {
            executor.shutdownNow();
            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        Map<String, Object> saved = row(id);
        assertThat(saved.get("version_number")).isEqualTo(5L);
        assertThat(((JsonNode) saved.get("timeline_data")).size()).isEqualTo(3);
        verify(publisher).publish(argThat(message -> message.draftCasefileId().equals(id)));
        verify(logging, times(2)).personalDataAccessLogAsync(any());
        clearInvocations(logging);
        mockMvc.perform(request(id, approvalBody())
            .with(authentication(DraftCasefileHttpFixture.token((short) 1, CHECK_VALIDATE_DRAFT_CASEFILES))))
            .andExpect(status().isConflict());
        assertThat(row(id)).isEqualTo(saved);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-10631")
    @JiraEpic("PO-10817")
    void mappingFailureRollsBackEveryColumnWithoutPublishingOrAudit() throws Exception {
        long id = submittedDraft();
        final Map<String, Object> before = row(id);
        AtomicInteger flushes = new AtomicInteger();
        doAnswer(invocation -> {
            Object saved = mockingDetails(repository).getMockCreationSettings()
                .getDefaultAnswer().answer(invocation);
            flushes.incrementAndGet();
            return saved;
        }).when(repository).saveAndFlush(any());
        doThrow(new IllegalStateException(PRIVATE)).when(getMapper).toResponse(any());
        mockMvc.perform(request(id, approvalBody())
            .with(authentication(DraftCasefileHttpFixture.token((short) 1, CHECK_VALIDATE_DRAFT_CASEFILES))))
            .andExpect(status().isInternalServerError());
        assertThat(flushes).hasValue(1);
        assertThat(row(id)).isEqualTo(before);
        verifyNoInteractions(publisher, logging);
    }

    @Test
    @JiraStory("PO-10631")
    @JiraEpic("PO-10817")
    void enclosingRollbackDiscardsDecisionWithoutAuditOrSend() throws Exception {
        final long id = submittedDraft();
        final Map<String, Object> before = row(id);
        var request = new DraftCasefileUpdateRequest().businessUnitId((short) 1)
            .casefileStatus(CasefileStatusEnum.PUBLISHING_PENDING);
        authenticateChecker();
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
                assertThat(service.updateDraftCasefile(id, request, "\"4\"").version()).isEqualTo(5L);
                verifyNoInteractions(publisher, logging);
                transaction.setRollbackOnly();
            });
        } finally {
            clearChecker();
        }
        assertThat(row(id)).isEqualTo(before);
        verifyNoInteractions(publisher, logging);
    }

    @Test
    @JiraStory("PO-10631")
    @JiraEpic("PO-10817")
    void lateFailureRollsBackDatabaseAfterAuditAndSimulatedSend() throws Exception {
        long id = submittedDraft();
        Map<String, Object> before = row(id);
        doAnswer(invocation -> {
            TransactionSynchronizationManager.registerSynchronization(
                new TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        throw new IllegalStateException("Synthetic commit failure");
                    }
                });
            return mockingDetails(repository).getMockCreationSettings()
                .getDefaultAnswer().answer(invocation);
        }).when(repository).saveAndFlush(any());
        mockMvc.perform(request(id, approvalBody())

            .with(authentication(DraftCasefileHttpFixture.token((short) 1, CHECK_VALIDATE_DRAFT_CASEFILES))))
            .andExpect(status().isInternalServerError());
        verify(publisher).publish(argThat(message -> message.draftCasefileId().equals(id)));
        assertThat(row(id)).isEqualTo(before);
        verify(logging, times(2)).personalDataAccessLogAsync(any());
    }

    private static void authenticateChecker() {
        SecurityContextHolder.getContext().setAuthentication(
            DraftCasefileHttpFixture.token((short) 1, CHECK_VALIDATE_DRAFT_CASEFILES));
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.1");
        RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    }

    private static void clearChecker() {
        SecurityContextHolder.clearContext();
        RequestContextHolder.resetRequestAttributes();
    }

    private MockHttpServletRequestBuilder request(long id, ObjectNode body) {
        return patch("/draft-casefiles/{id}", id).header("If-Match", "\"4\"").header("X-User-IP", "192.0.2.1")
            .contentType(MediaType.APPLICATION_JSON).content(body.toString());
    }

    private ObjectNode approvalBody() {
        return JSON.createObjectNode().put("business_unit_id", 1).put("casefile_status", "PUBLISHING_PENDING");
    }

    private long submittedDraft() throws Exception {
        String response = mockMvc.perform(post("/draft-casefiles").contentType(MediaType.APPLICATION_JSON)
                .content(DraftCasefileHttpFixture.requestBody())
                .with(authentication(DraftCasefileHttpFixture.token((short) 1))))
            .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        long id = JSON.readTree(response).get("draft_casefile_id").longValue();
        jdbc.update("""
            UPDATE draft_casefiles SET casefile_status = 'SUBMITTED', version_number = 4, submitted_by = 'BUU-INPUTTER',
                validated_by = 'BUU-3', validated_by_name = 'Synthetic Checker', validated_date = created_date,
                status_message = ?, account_id = 101, account_number = 'SYNTHETIC-101', timeline_data = ?::json
            WHERE draft_casefile_id = ?
            """, PRIVATE, """
                [{"username":"Synthetic Submitter","status":"Submitted","status_date":"2026-10-01T12:00:00Z"},
                 {"username":"Synthetic Checker","status":"Rejected","status_date":"2026-10-02T12:00:00Z",
                  "reason_text":"%s"}]
                """.formatted(PRIVATE), id);
        clearInvocations(logging);
        return id;
    }

    private Map<String, Object> row(long id) {
        Map<String, Object> row = new HashMap<>(jdbc.queryForMap(
            "SELECT * FROM draft_casefiles WHERE draft_casefile_id = ?", id));
        for (String column : List.of("casefile", "casefile_snapshot", "timeline_data")) {
            row.computeIfPresent(column, (key, value) -> JSON.readTree(value.toString()));
        }
        return row;
    }

}
