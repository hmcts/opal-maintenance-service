package uk.gov.hmcts.opal.logging;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.mockito.ArgumentCaptor;
import org.springframework.context.ApplicationEventPublisher;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.event.ApplicantAccountAlterationPersonalDataEvent;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ApplicantAccountAlterationPersonalDataLoggingTest {
    private static final Instant NOW = Instant.parse("2026-12-18T12:00:00Z");
    private final ApplicationEventPublisher events = mock(ApplicationEventPublisher.class);
    private final LoggingService transport = mock(LoggingService.class);
    private final ApplicantAccountAlterationPersonalDataLogging logging =
        new ApplicantAccountAlterationPersonalDataLogging(events, transport, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void onePayloadGroupsChangedSubjects() {
        when(transport.personalDataAccessLogAsync(any())).thenReturn(true);
        logging.onPersonalDataAlteration(event(Set.of(4L), Set.of(6L, 4L)));
        var details = payload();
        assertThat(details.getBusinessIdentifier()).isEqualTo("Amend Applicant Details");
        assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
        assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(details.getCreatedAt().toInstant()).isEqualTo(NOW);
        assertThat(details.getCreatedAt().getOffset()).isEqualTo(ZoneOffset.UTC);
        assertThat(details.getIpAddress()).isEqualTo("192.0.2.1");
        assertThat(details.getIndividuals()).extracting(i -> i.getType().getType() + ":" + i.getIdentifier())
            .containsExactly("RM_PARTY:4", "RM_THIRD_PARTY_CONTACT:4", "RM_THIRD_PARTY_CONTACT:6");
    }

    @Test
    void emptySubjectsDoNotPublishOrSubmit() {
        logging.publish(Set.of(), Set.of(), user(), "synthetic-correlation");
        logging.onPersonalDataAlteration(event(Set.of(), Set.of()));
        verifyNoInteractions(events, transport);
    }

    @Test
    void contactOnlyDoesNotInventParty() {
        when(transport.personalDataAccessLogAsync(any())).thenReturn(true);
        logging.onPersonalDataAlteration(event(Set.of(), Set.of(6L)));
        assertThat(payload().getIndividuals()).extracting(i -> i.getType().getType() + ":" + i.getIdentifier())
            .containsExactly("RM_THIRD_PARTY_CONTACT:6");
    }

    @Test
    void publicationCapturesMetadataAndCopiesSubjects() {
        var parties = new HashSet<>(Set.of(4L));
        var contacts = new HashSet<>(Set.of(6L));
        logging.publish(parties, contacts, user(), "synthetic-correlation");
        parties.clear();
        contacts.add(8L);
        var captured = ArgumentCaptor.forClass(ApplicantAccountAlterationPersonalDataEvent.class);
        verify(events).publishEvent(captured.capture());
        var event = captured.getValue();
        assertThat(event.partyIds()).containsExactly(4L);
        assertThat(event.contactIds()).containsExactly(6L);
        assertThat(event.userId()).isEqualTo(123L);
        assertThat(event.ipAddress()).isEqualTo("192.0.2.1");
        assertThat(event.occurredAt()).isEqualTo(NOW);
        assertThat(event.correlationId()).isEqualTo("synthetic-correlation");
        verifyNoInteractions(transport);
    }

    @Test
    void duplicateIdsAppearOncePerType() {
        when(transport.personalDataAccessLogAsync(any())).thenReturn(true);
        logging.onPersonalDataAlteration(event(new HashSet<>(List.of(4L, 4L)),
            new HashSet<>(List.of(4L, 6L, 6L))));
        assertThat(payload().getIndividuals()).extracting(i -> i.getType().getType() + ":" + i.getIdentifier())
            .containsExactly("RM_PARTY:4", "RM_THIRD_PARTY_CONTACT:4", "RM_THIRD_PARTY_CONTACT:6");
    }

    @Test
    void transportFalseDoesNotEscape() {
        when(transport.personalDataAccessLogAsync(any())).thenReturn(false);
        assertSafeFailure();
    }

    @Test
    void transportExceptionDoesNotEscape() {
        when(transport.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("PRIVATE_TRANSPORT"));
        assertSafeFailure();
    }

    private void assertSafeFailure() {
        Logger logger = (Logger) LoggerFactory.getLogger(ApplicantAccountAlterationPersonalDataLogging.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            assertThatCode(() -> logging.onPersonalDataAlteration(event(Set.of(4L), Set.of())))
                .doesNotThrowAnyException();
            verify(transport).personalDataAccessLogAsync(any());
            assertThat(appender.list).singleElement().satisfies(entry -> {
                assertThat(entry.getFormattedMessage()).contains("Amend Applicant Details", "synthetic-correlation")
                    .doesNotContain("PRIVATE_TRANSPORT", "192.0.2.1");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private PersonalDataProcessingLogDetails payload() {
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(transport).personalDataAccessLogAsync(captured.capture());
        return captured.getValue();
    }

    private static MaintenanceUser user() {
        return new MaintenanceUser(123L, "synthetic-bu-user", "Synthetic actor", "192.0.2.1");
    }

    private static ApplicantAccountAlterationPersonalDataEvent event(Set<Long> parties, Set<Long> contacts) {
        return new ApplicantAccountAlterationPersonalDataEvent(parties, contacts, 123L, "192.0.2.1", NOW,
            "synthetic-correlation");
    }
}
