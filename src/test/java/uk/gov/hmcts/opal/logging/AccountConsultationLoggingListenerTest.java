package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.slf4j.LoggerFactory;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.hmcts.opal.event.AccountParticipantCategory;
import uk.gov.hmcts.opal.event.AccountConsultationEvent;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class AccountConsultationLoggingListenerTest {
    private final LoggingService logging = mock(LoggingService.class);
    private final AccountConsultationLoggingListener listener =
        new AccountConsultationLoggingListener(logging);

    @AfterEach
    void clearRequestContext() {
        RequestContextHolder.resetRequestAttributes();
    }

    @ParameterizedTest
    @ValueSource(ints = {200, 204, 304, 412, 500})
    void waitsForCompletedHttpStatusAfterCommit(int status) {
        var request = new MockHttpServletRequest("GET", "/respondent-accounts/1/header");
        request.addHeader("If-None-Match", "\"7\"");
        var response = new MockHttpServletResponse();
        var attributes = new ServletRequestAttributes(request, response);
        RequestContextHolder.setRequestAttributes(attributes);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(event(Map.of(AccountParticipantCategory.RESPONDENT, List.of(101L))));
        verifyNoInteractions(logging);
        response.setStatus(status);
        attributes.requestCompleted();
        // The actual HTTP outcome decides publication, regardless of conditional request headers.
        if (status == 200) {
            verify(logging).personalDataAccessLogAsync(any());
        } else {
            verifyNoInteractions(logging);
        }
    }

    @Test
    void headDoesNotPublishConsultations() {
        var request = new MockHttpServletRequest("HEAD", "/respondent-accounts/1/header");
        var attributes = new ServletRequestAttributes(request, new MockHttpServletResponse());
        RequestContextHolder.setRequestAttributes(attributes);
        listener.onPersonalDataAccess(event(Map.of(AccountParticipantCategory.RESPONDENT, List.of(101L))));
        attributes.requestCompleted();
        verifyNoInteractions(logging);
    }

    @Test
    void multipleCommittedEventsInOneRequestAreAllPublished() {
        var attributes = new ServletRequestAttributes(new MockHttpServletRequest("GET", "/"),
            new MockHttpServletResponse());
        RequestContextHolder.setRequestAttributes(attributes);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(event(Map.of(AccountParticipantCategory.RESPONDENT, List.of(101L))));
        listener.onPersonalDataAccess(event(Map.of(AccountParticipantCategory.APPLICANT, List.of(201L))));
        verifyNoInteractions(logging);
        attributes.requestCompleted();
        verify(logging, times(2)).personalDataAccessLogAsync(any());
    }

    @Test
    void logsUniqueIdentifiersInEachNonemptyRoleAndCopiesTheEventInput() {
        var ids = new ArrayList<>(List.of(101L, 101L, 102L));
        Map<AccountParticipantCategory, List<Long>> groups = new EnumMap<>(AccountParticipantCategory.class);
        groups.put(AccountParticipantCategory.RESPONDENT, ids);
        groups.put(AccountParticipantCategory.APPLICANT, List.of());
        final var event = event(groups);
        ids.clear();
        groups.clear();
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(event);
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(capture.capture());
        var details = capture.getValue();
        assertThat(details.getBusinessIdentifier()).isEqualTo("View Account Details - Respondent");
        assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
        assertThat(details.getIndividuals()).extracting(value -> value.getIdentifier()).containsExactly("101", "102");
        assertThat(details.getIndividuals()).allSatisfy(value ->
            assertThat(value.getType().getType()).isEqualTo("RM_PARTY_ID"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void publicationFailureDoesNotPropagateOrPreventOtherRolePublication(boolean throwsException) {
        if (throwsException) {
            when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("Synthetic private"));
        } else {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        }
        assertThatCode(() -> listener.onPersonalDataAccess(event(Map.of(
            AccountParticipantCategory.RESPONDENT, List.of(101L),
            AccountParticipantCategory.APPLICANT, List.of(201L)))))
            .doesNotThrowAnyException();
        verify(logging, times(2)).personalDataAccessLogAsync(any());
    }

    @Test
    void makesNoIntegrationCallForAnEmptyEvent() {
        listener.onPersonalDataAccess(event(Map.of()));
        verifyNoInteractions(logging);
    }

    @Test
    void minorCreditorUsesLivePartyIdentifier() {
        var category = assertDoesNotThrow(() -> AccountParticipantCategory.valueOf("MINOR_CREDITOR"));
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(new AccountConsultationEvent(42L, "192.0.2.101",
            Instant.parse("2026-12-09T12:00:00Z"), "minor-creditor-operation",
            Map.of(category, List.of(940011L, 940011L))));
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(capture.capture());
        var details = capture.getValue();
        assertThat(details.getBusinessIdentifier()).isEqualTo("View Account Details - Minor Creditor");
        assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
        assertThat(details.getIndividuals()).singleElement().satisfies(identifier -> {
            assertThat(identifier.getIdentifier()).isEqualTo("940011");
            assertThat(identifier.getType().getType()).isEqualTo("RM_PARTY_ID");
        });
        assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("42");
        assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(details.getCreatedAt()).isEqualTo(Instant.parse("2026-12-09T12:00:00Z").atOffset(ZoneOffset.UTC));
        assertThat(details.getIpAddress()).isEqualTo("192.0.2.101");
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void minorCreditorPublicationFailureIsSafe(boolean throwsException) {
        var category = assertDoesNotThrow(() -> AccountParticipantCategory.valueOf("MINOR_CREDITOR"));
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(invocation -> {
            if (throwsException) {
                throw new IllegalStateException("SYNTHETIC_PRIVATE_MINOR_CREDITOR");
            }
            return false;
        });
        var logger = (Logger) LoggerFactory.getLogger(AccountConsultationLoggingListener.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatCode(() -> listener.onPersonalDataAccess(event(Map.of(category, List.of(940011L)))))
                .doesNotThrowAnyException();
            verify(logging).personalDataAccessLogAsync(any());
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getFormattedMessage())
                    .contains("operation=View Account Details - Minor Creditor", "operation_id=synthetic-operation-id")
                    .doesNotContain("SYNTHETIC_PRIVATE_MINOR_CREDITOR", "940011");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    @Test
    void sameNumericIdsRemainDifferentIdentifierTypesAndSnapshotPerCategory() {
        var ids = new ArrayList<>(List.of(42L, 42L));
        Map<AccountParticipantCategory, List<Long>> groups = new EnumMap<>(AccountParticipantCategory.class);
        groups.put(AccountParticipantCategory.RESPONDENT, ids);
        groups.put(AccountParticipantCategory.THIRD_PARTY, ids);
        groups.put(AccountParticipantCategory.EMPLOYER, ids);
        groups.put(AccountParticipantCategory.APPLICANT, List.of());
        final var event = event(groups);
        ids.clear();
        groups.clear();
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        listener.onPersonalDataAccess(event);
        var capture = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging, times(3)).personalDataAccessLogAsync(capture.capture());
        assertThat(capture.getAllValues()).extracting(PersonalDataProcessingLogDetails::getBusinessIdentifier)
            .containsExactly("View Account Details - Respondent", "View Account Details - Third Party",
                "View Account Details - Employer");
        assertThat(capture.getAllValues()).extracting(value -> value.getIndividuals().getFirst().getType().getType())
            .containsExactly("RM_PARTY_ID", "RM_THIRD_PARTY_CONTACT_ID", "RM_DEBTOR_DETAIL_ID");
        assertThat(capture.getAllValues()).allSatisfy(value -> {
            assertThat(value.getIndividuals()).singleElement().satisfies(id ->
                assertThat(id.getIdentifier()).isEqualTo("42"));
            assertThat(value.getCreatedBy().getIdentifier()).isEqualTo("123");
            assertThat(value.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
            assertThat(value.getCreatedAt()).isEqualTo(Instant.parse("2026-11-24T12:00:00Z").atOffset(ZoneOffset.UTC));
            assertThat(value.getIpAddress()).isEqualTo("192.0.2.1");
            assertThat(value.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
        });
        assertThat(event.participantIdsByCategory()).doesNotContainKey(AccountParticipantCategory.APPLICANT);
        assertThatThrownBy(() -> event.participantIdsByCategory().clear())
            .isInstanceOf(UnsupportedOperationException.class);
    }

    @ParameterizedTest
    @CsvSource({"Respondent,false", "Respondent,true", "Third Party,false", "Third Party,true",
        "Employer,false", "Employer,true"})
    void publisherFailureDoesNotPreventRemainingGroups(String failingGroup, boolean throwsException) {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(invocation -> {
            PersonalDataProcessingLogDetails value = invocation.getArgument(0);
            if (value.getBusinessIdentifier().equals("View Account Details - " + failingGroup)) {
                if (throwsException) {
                    throw new IllegalStateException("SYNTHETIC_PRIVATE_ACCOUNT_VALUE");
                }
                return false;
            }
            return true;
        });
        Logger logger = (Logger) LoggerFactory.getLogger(AccountConsultationLoggingListener.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            listener.onPersonalDataAccess(event(Map.of(AccountParticipantCategory.RESPONDENT, List.of(42L),
                AccountParticipantCategory.THIRD_PARTY, List.of(42L),
                AccountParticipantCategory.EMPLOYER, List.of(42L))));
            verify(logging, times(3)).personalDataAccessLogAsync(any());
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getFormattedMessage()).contains("operation=View Account Details - " + failingGroup)
                    .contains("operation_id=synthetic-operation-id").doesNotContain("SYNTHETIC_PRIVATE_ACCOUNT_VALUE");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private static AccountConsultationEvent event(Map<AccountParticipantCategory, List<Long>> groups) {
        return new AccountConsultationEvent(123L, "192.0.2.1", Instant.parse("2026-11-24T12:00:00Z"),
            "synthetic-operation-id", groups);
    }
}
