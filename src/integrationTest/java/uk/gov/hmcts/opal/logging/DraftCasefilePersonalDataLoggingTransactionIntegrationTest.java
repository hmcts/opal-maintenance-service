package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jms.UncategorizedJmsException;
import org.springframework.jms.core.JmsTemplate;
import org.springframework.jms.core.MessagePostProcessor;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.common.exception.DownstreamServiceUnavailableException;
import uk.gov.hmcts.opal.event.DraftCasefileListPersonalDataEvent;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent.Operation;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.event.DraftCasefilePersonalDataEvent;
import uk.gov.hmcts.opal.generated.model.CasefileType;
import uk.gov.hmcts.opal.generated.model.DraftCasefileAddRequest;
import uk.gov.hmcts.opal.logging.integration.config.PdpoAsyncProperties;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.mapper.PdpoQueueLogDetailsMapperImpl;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.logging.integration.service.LoggingServiceImpl;
import uk.gov.hmcts.opal.logging.integration.service.PdpoAsyncPublisherImpl;
import uk.gov.hmcts.opal.logging.integration.service.PdpoSyncPublisher;
import uk.gov.hmcts.opal.mapper.DraftCasefileMapper;
import uk.gov.hmcts.opal.repository.DraftCasefileRepository;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false",
    "management.health.redis.enabled=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class DraftCasefilePersonalDataLoggingTransactionIntegrationTest extends BaseIntegrationTest {

    private static final Instant SUBMITTED = Instant.parse("2026-10-01T12:00:00.123456Z");
    @Autowired
    private ApplicationEventPublisher events;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private DraftCasefileRepository repository;
    @Autowired
    private DraftCasefileMapper mapper;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DraftCasefileParticipantCategoryResolver categoryResolver;
    @MockitoBean
    private LoggingService logging;
    private Long savedId;

    @AfterEach
    void cleanUpOwnRows() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            if (savedId != null) {
                repository.deleteById(savedId);
                repository.flush();
            }
            jdbc.update("DELETE FROM business_units WHERE business_unit_id = 31012");
        });
    }

    @Test
    @JiraStory("PO-10252")
    @JiraEpic("PO-6506")
    void auditsBeforeDraftIsVisibleInANewTransaction() {
        AtomicInteger verifiedReads = new AtomicInteger();
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(invocation -> {
            PersonalDataProcessingLogDetails details = invocation.getArgument(0);
            TransactionTemplate independentRead = new TransactionTemplate(transactionManager);
            independentRead.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            independentRead.executeWithoutResult(transaction -> {
                assertThat(repository.findById(savedId)).isEmpty();
                assertThat(details.getIndividuals().getFirst().getIdentifier()).isEqualTo(savedId.toString());
                assertThat(details.getCreatedAt().toInstant()).isEqualTo(SUBMITTED);
                verifiedReads.incrementAndGet();
            });
            return true;
        });
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            saveDraftAndPublish();
            verifyNoInteractions(logging);
        });
        verify(logging, times(4)).personalDataAccessLogAsync(any());
        assertThat(verifiedReads).hasValue(4);
        assertThat(repository.findById(savedId)).isPresent();
    }

    @Test
    @JiraStory("PO-10252")
    @JiraEpic("PO-6506")
    void rollbackDoesNotPublishOrPersistDraft() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            saveDraftAndPublish();
            verifyNoInteractions(logging);
            transaction.setRollbackOnly();
        });
        verifyNoInteractions(logging);
        assertThat(repository.findById(savedId)).isEmpty();
        savedId = null;
    }

    @Test
    @JiraStory("PO-10630")
    @JiraEpic("PO-10817")
    void resubmissionAuditsAtCommitBoundary() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            events.publishEvent(resubmissionEvent());
            verifyNoInteractions(logging);
        });
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(4)).personalDataAccessLogAsync(captured.capture());
        assertThat(captured.getAllValues()).allSatisfy(details -> {
            assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
            assertThat(details.getBusinessIdentifier()).startsWith("Resubmit Draft Casefile - ");
        });
    }

    @Test
    @JiraStory("PO-10630")
    @JiraEpic("PO-10817")
    void resubmissionRollbackAndOutsideTransactionDoNotPublish() {
        new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            events.publishEvent(resubmissionEvent());
            verifyNoInteractions(logging);
            transaction.setRollbackOnly();
        });
        events.publishEvent(resubmissionEvent());
        verifyNoInteractions(logging);
    }

    private static DraftCasefilePersonalDataEvent resubmissionEvent() {
        return new DraftCasefilePersonalDataEvent(Operation.RESUBMISSION, 123L, 99L, "192.0.2.1", SUBMITTED,
            EnumSet.allOf(ParticipantCategory.class));
    }

    @Test
    @JiraStory("PO-10616")
    @JiraEpic("PO-10817")
    void viewAuditsAtReadOnlyCommitBoundary() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        readOnly.executeWithoutResult(transaction -> {
            events.publishEvent(viewEvent());
            verifyNoInteractions(logging);
        });
        ArgumentCaptor<PersonalDataProcessingLogDetails> details =
            ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(4)).personalDataAccessLogAsync(details.capture());
        assertThat(details.getAllValues()).allSatisfy(entry -> {
            assertThat(entry.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
            assertThat(entry.getCreatedAt().toInstant()).isEqualTo(SUBMITTED);
        });
    }

    @Test
    @JiraStory("PO-10616")
    @JiraEpic("PO-10817")
    void viewWithMultipleIndividualsPerCategoryLogsDraftIdentifierOnce() {
        var casefile = JsonMapper.builder().build().readTree("""
            {"minor_creditors":[
              {"party_details":{"individual_details":{"surname":"Synthetic One"}},
               "bank_account_details":{"uk_bank_details":{"account_name":"Synthetic Bank One"}}},
              {"party_details":{"individual_details":{"surname":"Synthetic Two"}},
               "bank_account_details":{"uk_bank_details":{"account_name":"Synthetic Bank Two"}}}
            ]}
            """);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        readOnly.executeWithoutResult(transaction -> {
            events.publishEvent(new DraftCasefilePersonalDataEvent(Operation.VIEW, 123L, 99L,
                "192.0.2.1", SUBMITTED, categoryResolver.resolve(casefile)));
            verifyNoInteractions(logging);
        });

        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(4)).personalDataAccessLogAsync(captured.capture());
        assertThat(captured.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactlyInAnyOrder("View Draft Casefile - Respondent",
                "View Draft Casefile - Applicant / Beneficiary", "View Draft Casefile - Related parties",
                "View Draft Casefile - Minor Creditor");
        assertThat(captured.getAllValues()).allSatisfy(details -> {
            assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
            assertThat(details.getIndividuals()).singleElement().satisfies(identifier -> {
                assertThat(identifier.getIdentifier()).isEqualTo("123");
                assertThat(identifier.getType().getType()).isEqualTo("RM_DRAFT_CASEFILE");
            });
        });
    }

    @Test
    @JiraStory("PO-10616")
    @JiraEpic("PO-10817")
    void viewRollbackDoesNotPublish() {
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        readOnly.executeWithoutResult(transaction -> {
            events.publishEvent(viewEvent());
            verifyNoInteractions(logging);
            transaction.setRollbackOnly();
        });
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-10616")
    @JiraEpic("PO-10817")
    void viewOutsideTransactionDoesNotPublish() {
        events.publishEvent(viewEvent());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-10252")
    @JiraEpic("PO-6506")
    void eventOutsideTransactionDoesNotPublish() {
        events.publishEvent(event(123L));
        verifyNoInteractions(logging);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-10252")
    @JiraEpic("PO-6506")
    void publisherFailureRollsBackDraftAndStopsAudit(boolean throwsException) {
        if (throwsException) {
            when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("Synthetic failure"));
        } else {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        }
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(transaction -> {
            saveDraftAndPublish();
            verifyNoInteractions(logging);
        })).isInstanceOf(DownstreamServiceUnavailableException.class).hasNoCause();
        assertThat(repository.findById(savedId)).isEmpty();
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-10252")
    @JiraEpic("PO-6506")
    void realPublisherFailureUsesApplicationLoggingConfigurationWithoutExposingPayloadOrException() {
        JmsTemplate jms = mock(JmsTemplate.class);
        doThrow(new UncategorizedJmsException("SYNTHETIC_CASEFILE SYNTHETIC_NAME SYNTHETIC_BANK",
            new IllegalStateException("SYNTHETIC_RAW_EXCEPTION")))
            .when(jms).convertAndSend(eq("synthetic-pdpo"), any(), any(MessagePostProcessor.class));
        PdpoAsyncProperties properties = new PdpoAsyncProperties("amqp", "", "synthetic-pdpo", "PDPO",
            2, Duration.ZERO, Duration.ofSeconds(1));
        PdpoAsyncPublisherImpl publisher = new PdpoAsyncPublisherImpl(jms, properties,
            new PdpoQueueLogDetailsMapperImpl());
        LoggingService realLogging = new LoggingServiceImpl(publisher, mock(PdpoSyncPublisher.class));
        DraftCasefilePersonalDataLoggingListener listener = new DraftCasefilePersonalDataLoggingListener(realLogging);
        Logger root = (Logger) LoggerFactory.getLogger(Logger.ROOT_LOGGER_NAME);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        root.addAppender(appender);
        try {
            assertThatThrownBy(() -> listener.onPersonalDataAccess(
                new DraftCasefilePersonalDataEvent(Operation.SUBMISSION, 987654321L, 987654322L,
                    "192.0.2.77", SUBMITTED, Set.of(ParticipantCategory.RESPONDENT))))
                .isInstanceOf(DownstreamServiceUnavailableException.class).hasNoCause();
            verify(jms, times(properties.maxRetries())).convertAndSend(eq("synthetic-pdpo"), any(),
                any(MessagePostProcessor.class));
            assertThat(properties.retryDelay()).isEqualTo(Duration.ZERO);
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getLevel()).isEqualTo(Level.ERROR);
                assertThat(entry.getFormattedMessage())
                    .isEqualTo("Draft Casefile personal data logging failed for role RESPONDENT");
                assertThat(entry.getThrowableProxy()).isNull();
            });
            assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .allSatisfy(message -> assertThat(message).doesNotContain("SYNTHETIC", "987654321", "987654322",
                    "192.0.2.77", "logDetails", "individuals"));
        } finally {
            root.detachAppender(appender);
            appender.stop();
        }
    }

    private void saveDraftAndPublish() {
        jdbc.update("""
            INSERT INTO business_units
                (business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language)
            VALUES (31012, 'ZD12', 'Synthetic Logging Unit', 'Area', false)
            """);
        DraftCasefileAddRequest request = new DraftCasefileAddRequest().businessUnitId((short) 31012)
            .casefileType(CasefileType.REMO_IN).casefile(JsonMapper.builder().build().readTree("""
                {"respondent_account":{"respondent":{"party_details":{"organisation":false,
                  "individual_details":{"surname":"Synthetic"}}}},"applicant":{"party_details":{
                  "organisation":true,"organisation_details":{"organisation_name":"Synthetic Organisation"}}}}
                """));
        savedId = repository.saveAndFlush(mapper.toEntity(request,
            new MaintenanceUser(99L, "synthetic-bu-user", "Synthetic User", null), SUBMITTED)).getDraftCasefileId();
        events.publishEvent(event(savedId));
    }

    private static DraftCasefilePersonalDataEvent viewEvent() {
        return new DraftCasefilePersonalDataEvent(Operation.VIEW, 123L, 99L, "192.0.2.1", SUBMITTED,
            EnumSet.allOf(ParticipantCategory.class));
    }

    private static DraftCasefilePersonalDataEvent event(Long id) {
        return new DraftCasefilePersonalDataEvent(Operation.SUBMISSION, id, 99L, "192.0.2.1", SUBMITTED,
            EnumSet.allOf(ParticipantCategory.class));
    }

    @Test
    @JiraStory("PO-10620")
    @JiraEpic("PO-10817")
    void listEventAuditsAtReadOnlyCommitBoundary() {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        var event = new DraftCasefileListPersonalDataEvent(99L, "192.0.2.1", SUBMITTED,
            Map.of(ParticipantCategory.RESPONDENT, List.of(123L, 456L)));
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        readOnly.executeWithoutResult(transaction -> {
            events.publishEvent(event);
            verifyNoInteractions(logging);
        });
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-10620")
    @JiraEpic("PO-10817")
    void listEventRollbackAndOutsideTransactionDoNotPublish() {
        var event = new DraftCasefileListPersonalDataEvent(99L, "192.0.2.1", SUBMITTED,
            Map.of(ParticipantCategory.RESPONDENT, List.of(123L)));
        TransactionTemplate readOnly = new TransactionTemplate(transactionManager);
        readOnly.setReadOnly(true);
        readOnly.executeWithoutResult(transaction -> {
            events.publishEvent(event);
            transaction.setRollbackOnly();
        });
        events.publishEvent(event);
        verifyNoInteractions(logging);
    }

}
