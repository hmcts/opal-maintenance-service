package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.dto.ApplicantAccountSummaryData;
import uk.gov.hmcts.opal.event.ApplicantAccountSummaryPersonalDataEvent;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.ApplicantAccountSummaryRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real HTTP, service, mapper and transaction boundaries; only persistence and external integrations are mocked. */
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true"})
class ApplicantAccountAtAGlanceIntegrationTest extends BaseIntegrationTest {
    private static final String PATH = "/applicant-accounts/9000000003/at-a-glance";
    private static final String FLAG = "release-1c-rm-account-details";
    @Autowired private MockMvc mvc;
    @Autowired private ApplicationEventPublisher events;
    @MockitoSpyBean private PlatformTransactionManager transactionManager;
    @MockitoBean private ApplicantAccountSummaryRepository repository;
    @MockitoBean private LDClientInterface flags;
    @MockitoBean private LoggingService logging;

    @BeforeEach
    void setup() {
        when(flags.boolVariation(eq(FLAG), any(LDContext.class), anyBoolean())).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void successReturnsApprovedProjectionAndLogsBothPeopleAfterCommit() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data()));
        request().andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.respondent_account_id").value("101"))
            .andExpect(jsonPath("$.respondent_account_number").value("SYNTH-R"))
            .andExpect(jsonPath("$.is_creditor").value(true))
            .andExpect(jsonPath("$.payout_status.payment_method").value("BACS payments"))
            .andExpect(jsonPath("$.payout_status.payment_hold").value(false))
            .andExpect(jsonPath("$.applicant_account_party.contact_details").doesNotExist())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotExist())
            .andExpect(jsonPath("$.respondent_individual_details.date_of_birth").doesNotExist());
        var payload = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(payload.capture());
        assertThat(payload.getValue().getIndividuals()).extracting(i -> i.getType().getType() + ":" + i.getIdentifier())
            .containsExactly("RM_PARTY:9000000004", "RM_PARTY:9000000005");
        assertThat(payload.getValue().getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(payload.getValue().getCreatedAt().getOffset().getTotalSeconds()).isZero();
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void organisationStillLogsRespondentButNoOrganisationOrPayout() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data().toBuilder().organisation(true)
            .organisationName("Synthetic organisation").isCreditor(false).build()));
        request().andExpect(status().isOk()).andExpect(jsonPath("$.payout_status").doesNotExist())
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details").doesNotExist());
        var payload = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(payload.capture());
        assertThat(payload.getValue().getIndividuals()).extracting(i -> i.getIdentifier())
            .containsExactly("9000000005");
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void repeatedPersonInBothRolesIsLoggedOnce() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data().toBuilder()
            .respondentPartyId(9000000004L).build()));
        request().andExpect(status().isOk());
        var payload = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(payload.capture());
        assertThat(payload.getValue().getIndividuals()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void loggingFailurePreservesSuccessAndWritesSafeDiagnostic(boolean throwsException, CapturedOutput output)
        throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data()));
        if (throwsException) {
            when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("PRIVATE_TRANSPORT"));
        } else {
            when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        }
        request().andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.applicant_account_party.party_id").value("9000000004"));
        assertThat(output.getAll()).contains("Applicant At a Glance Consultation logging submission failed",
            "operation_id=").doesNotContain("PRIVATE_TRANSPORT");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "not-a-number", "9223372036854775808"})
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void invalidIdDoesNotReadOrLog(String id) throws Exception {
        mvc.perform(get("/applicant-accounts/" + id + "/at-a-glance").with(authentication(
            DraftCasefileHttpFixture.token((short) 1, MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isBadRequest())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(repository, logging);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void noAssociationIs404WithoutProcessingEvent() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of());
        request().andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Applicant account not found."))
            .andExpect(jsonPath("$.operation_id").isString()).andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void ambiguousAssociationAndNullVersionAreSafe500WithoutProcessing() throws Exception {
        for (List<ApplicantAccountSummaryData> rows : List.of(List.of(data(), data()),
            List.of(data().toBuilder().versionNumber(null).build()))) {
            when(repository.findByAccountId(9000000003L)).thenReturn(rows);
            request().andExpect(status().isInternalServerError()).andExpect(jsonPath("$.detail")
                .value("An unexpected error occurred while processing your request"))
                .andExpect(header().doesNotExist("ETag"));
        }
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void databaseUnavailableIs503WithoutProcessing() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenThrow(new DataAccessResourceFailureException("PRIVATE_DB"));
        request().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail")
            .value("Opal database is currently unavailable"));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void deniedPermissionDoesNotReadOrLog() throws Exception {
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1))))
            .andExpect(status().isForbidden());
        verifyNoInteractions(repository, logging);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void unauthenticatedRequestDoesNotReadOrLog() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        verifyNoInteractions(repository, logging);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void disabledOrUnavailableFlagPreventsAccountProcessing(boolean unavailable) throws Exception {
        when(flags.boolVariation(eq(FLAG), any(LDContext.class), anyBoolean()))
            .thenAnswer(invocation -> unavailable ? invocation.getArgument(2) : false);
        request().andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Feature Disabled"));
        verifyNoInteractions(repository, logging);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void eventIsSubmittedOnlyAfterCommitAndNeverAfterRollbackOrOutsideTransaction() {
        events.publishEvent(event());
        verifyNoInteractions(logging);
        new TransactionTemplate(transactionManager).executeWithoutResult(state -> {
            events.publishEvent(event());
            verifyNoInteractions(logging);
            state.setRollbackOnly();
        });
        verifyNoInteractions(logging);
        new TransactionTemplate(transactionManager).executeWithoutResult(state -> {
            events.publishEvent(event());
            verifyNoInteractions(logging);
        });
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void commitFailureDoesNotSubmitSuccessfulProcessing() {
        assertThatThrownBy(() -> new TransactionTemplate(transactionManager).executeWithoutResult(state -> {
            events.publishEvent(event());
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void beforeCommit(boolean readOnly) {
                    throw new IllegalStateException("Synthetic commit failure");
                }
            });
        })).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void unavailableDatabaseAtTransactionStartReturns503WithoutReadOrLog() throws Exception {
        doThrow(new CannotCreateTransactionException("PRIVATE_CONNECTION"))
            .when(transactionManager).getTransaction(any());
        request().andExpect(status().isServiceUnavailable()).andExpect(jsonPath("$.detail")
            .value("Opal database is currently unavailable")).andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(repository, logging);
    }

    private ResultActions request() throws Exception {
        return mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 2,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))));
    }

    private static ApplicantAccountSummaryPersonalDataEvent event() {
        return new ApplicantAccountSummaryPersonalDataEvent(Set.of(9000000004L), 123L, "192.0.2.1",
            Instant.parse("2026-12-17T12:00:00Z"), "synthetic-correlation");
    }

    private static ApplicantAccountSummaryData data() {
        return ApplicantAccountSummaryData.builder().applicantAccountId(9000000003L)
            .applicantAccountPartyId(9000000002L)
            .partyId(9000000004L).accountNumber("SYNTH-A").versionNumber(7L).payByBacs(true).isCreditor(true)
            .organisation(false).forenames("Synthetic").surname("Applicant").birthDate(LocalDate.of(2000, 1, 1))
            .restrictPersonalInformation(false).addressLine1("Synthetic address").countryId(1L)
            .respondentAccountId(101L).respondentAccountNumber("SYNTH-R").respondentPartyId(9000000005L)
            .respondentForenames("Synthetic").respondentSurname("Respondent")
            .respondentRestrictPersonalInformation(false).build();
    }
}
