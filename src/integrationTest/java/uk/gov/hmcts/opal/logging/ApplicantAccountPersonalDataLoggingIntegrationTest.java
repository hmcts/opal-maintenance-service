package uk.gov.hmcts.opal.logging;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.dto.ApplicantAccountData;
import uk.gov.hmcts.opal.event.ApplicantAccountPersonalDataEvent;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real service transaction and HTTP boundary; only persistence, flags and logging transport are mocked. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true"})
class ApplicantAccountPersonalDataLoggingIntegrationTest extends BaseIntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String FLAG = "release-1c-rm-account-details";
    private static final String PATH = "/applicant-accounts/9000000003";
    @Autowired private MockMvc mvc;
    @Autowired private ApplicationEventPublisher events;
    @Autowired private PlatformTransactionManager transactionManager;
    @MockitoBean private ApplicantAccountRepository repository;
    @MockitoBean private LDClientInterface flags;
    @MockitoBean private LoggingService logging;

    @BeforeEach
    void setUp() {
        when(flags.boolVariation(eq(FLAG), any(LDContext.class), anyBoolean())).thenReturn(true);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void acceptedSubmissionReturnsDetailsAndLogsOnlyReturnedSubjectsOnce() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data(false, true)));
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        Instant before = Instant.now();
        request().andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""));
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(captured.capture());
        var details = captured.getValue();
        assertThat(details.getBusinessIdentifier()).isEqualTo("View Account Details");
        assertThat(details.getCategory()).isEqualTo(PersonalDataProcessingCategory.CONSULTATION);
        assertThat(details.getCreatedBy().getType().getType()).isEqualTo("OPAL_USER_ID");
        assertThat(details.getCreatedBy().getIdentifier()).isEqualTo("123");
        assertThat(details.getCreatedAt().toInstant()).isBetween(before, Instant.now());
        assertThat(details.getCreatedAt().getOffset().getTotalSeconds()).isZero();
        assertThat(details.getIpAddress()).isEqualTo("192.0.2.1");
        assertThat(details.getIndividuals()).extracting(item -> item.getType().getType() + ":" + item.getIdentifier())
            .containsExactly("RM_PARTY:9000000004", "RM_THIRD_PARTY_CONTACT:9000000006");
        assertThat(details.toString()).doesNotContain("Synthetic", "PRIVATE", "9000000001", "9000000002",
            "9000000003", "9000000005");
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void rejectedSubmissionReturns503WithoutApplicantDataOrEtag() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data(false, false)));
        when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        request().andExpect(status().isServiceUnavailable()).andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.applicant_account_party").doesNotExist())
            .andExpect(jsonPath("$.operation_id").isString());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void transportExceptionReturnsSanitized503() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data(false, false)));
        when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("PRIVATE_TRANSPORT"));
        request().andExpect(status().isServiceUnavailable()).andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.applicant_account_party").doesNotExist())
            .andExpect(result -> assertThat(result.getResponse().getContentAsString())
                .doesNotContain("PRIVATE_TRANSPORT", "Synthetic", "9000000004"));
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void organisationWithoutReturnedIndividualDoesNotSubmitEvenWithStoredContact() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data(true, true)));
        request().andExpect(status().isOk());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void missingAndAmbiguousAssociationsDoNotSubmit() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of());
        request().andExpect(status().isNotFound());
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data(false, false), data(false, false)));
        request().andExpect(status().isInternalServerError());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void deniedInvalidAndDisabledRequestsDoNotSubmit() throws Exception {
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1))))
            .andExpect(status().isForbidden());
        mvc.perform(get("/applicant-accounts/0").with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS)))).andExpect(status().isBadRequest());
        when(flags.boolVariation(eq(FLAG), any(LDContext.class), anyBoolean())).thenReturn(false);
        request().andExpect(status().isNotFound());
        verifyNoInteractions(repository, logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void individualWithoutContactLogsPartyOnce() throws Exception {
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(data(false, false)));
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        request().andExpect(status().isOk());
        var captured = ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(captured.capture());
        assertThat(captured.getValue().getIndividuals()).extracting(item -> item.getType().getType()
            + ":" + item.getIdentifier()).containsExactly("RM_PARTY:9000000004");
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void invalidRepresentationOrContactIdentifierFailsBeforeSubmission() throws Exception {
        var stored = data(false, true);
        ((tools.jackson.databind.node.ObjectNode) stored.party()).remove("forenames");
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(stored));
        request().andExpect(status().isInternalServerError());
        stored = data(false, true);
        ((tools.jackson.databind.node.ObjectNode) stored.thirdParty()).remove("third_party_contact_id");
        when(repository.findByAccountId(9000000003L)).thenReturn(List.of(stored));
        request().andExpect(status().isInternalServerError());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void submitsDuringReadOnlyCommitRatherThanDuringEventPublication() {
        when(logging.personalDataAccessLogAsync(any())).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            return true;
        });
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        transaction.executeWithoutResult(status -> {
            events.publishEvent(event());
            verifyNoInteractions(logging);
        });
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void rollbackAndOutsideTransactionDoNotSubmit() {
        var transaction = new TransactionTemplate(transactionManager);
        transaction.setReadOnly(true);
        transaction.executeWithoutResult(status -> {
            events.publishEvent(event());
            status.setRollbackOnly();
        });
        events.publishEvent(event());
        verifyNoInteractions(logging);
    }

    private static ApplicantAccountPersonalDataEvent event() {
        return new ApplicantAccountPersonalDataEvent(9000000004L, null, 123L, "192.0.2.1",
            Instant.parse("2026-12-17T12:00:00Z"));
    }

    private org.springframework.test.web.servlet.ResultActions request() throws Exception {
        return mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))).with(request -> {
                request.setRemoteAddr("192.0.2.1");
                return request;
            }));
    }

    private static ApplicantAccountData data(boolean organisation, boolean contact) {
        var party = JSON.readTree("""
            {"party_id":9000000004,"organisation":false,"forenames":"Synthetic","surname":"Applicant",
             "address_line_1":"Synthetic address","country_id":1,"restrict_personal_information":false}
            """);
        if (organisation) {
            ((tools.jackson.databind.node.ObjectNode) party).put("organisation", true)
                .put("organisation_name", "Synthetic Organisation").put("foreign_authority_reference", "SYNTH");
        }
        return new ApplicantAccountData(JSON.readTree("""
            {"creditor_account_id":9000000003,"business_unit_id":1,"account_number":"SYNTH","version_number":7}
            """), party, contact ? JSON.readTree("""
                {"third_party_contact_id":9000000006,"name_organisation":"Synthetic Contact",
                 "relationship":"Synthetic relationship","address_line_1":"Synthetic address","country":1}
                """) : JSON.nullNode(), JSON.readTree("""
                    [{"alias_id":9000000005,"sequence_number":1,"forenames":"Synthetic","surname":"Alias"}]
                    """), 9000000001L, 9000000002L);
    }
}
