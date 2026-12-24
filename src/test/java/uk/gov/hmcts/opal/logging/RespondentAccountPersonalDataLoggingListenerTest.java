package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import uk.gov.hmcts.opal.common.exception.DownstreamServiceUnavailableException;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent;
import uk.gov.hmcts.opal.event.RespondentAccountPersonalDataEvent.ParticipantCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;

import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class RespondentAccountPersonalDataLoggingListenerTest {

    private final LoggingService logging = mock(LoggingService.class);
    private final RespondentAccountPersonalDataLoggingListener listener =
        new RespondentAccountPersonalDataLoggingListener(logging);

    @Test
    void logsUniqueIdentifiersInEachNonemptyRoleAndCopiesTheEventInput() {
        var ids = new ArrayList<>(List.of(101L, 101L, 102L));
        Map<ParticipantCategory, List<Long>> groups = new EnumMap<>(ParticipantCategory.class);
        groups.put(ParticipantCategory.RESPONDENT, ids);
        groups.put(ParticipantCategory.APPLICANT, List.of());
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
            assertThat(value.getType().getType()).isEqualTo("RM_PARTY"));
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void firstPublicationFailureStopsFurtherSubmissionsAndOmitsPrivateCause(boolean throwsException) {
        if (throwsException) {
            when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("Synthetic private"));
        } else {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        }
        assertThatThrownBy(() -> listener.onPersonalDataAccess(event(Map.of(
            ParticipantCategory.RESPONDENT, List.of(101L), ParticipantCategory.APPLICANT, List.of(201L)))))
            .isInstanceOf(DownstreamServiceUnavailableException.class)
            .hasMessage("The personal data logging queue is currently unavailable")
            .hasNoCause();
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    void makesNoIntegrationCallForAnEmptyEvent() {
        listener.onPersonalDataAccess(event(Map.of()));
        verifyNoInteractions(logging);
    }

    private static RespondentAccountPersonalDataEvent event(Map<ParticipantCategory, List<Long>> groups) {
        return new RespondentAccountPersonalDataEvent(123L, "192.0.2.1", Instant.parse("2026-11-24T12:00:00Z"),
            "synthetic-operation-id", groups);
    }
}
