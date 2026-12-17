package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;
import uk.gov.hmcts.opal.repository.ApplicantAccountHeaderRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.math.BigDecimal;
import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real HTTP, admission, service, mapping and transaction boundary; persistence is mocked here only. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true"})
class ApplicantAccountHeaderIntegrationTest extends BaseIntegrationTest {
    private static final String FLAG = "release-1c-rm-account-details";
    @Autowired private MockMvc mvc;
    @MockitoBean private ApplicantAccountHeaderRepository repository;
    @MockitoBean private LDClientInterface flags;
    @MockitoSpyBean private PlatformTransactionManager transactionManager;

    @BeforeEach
    void setup() {
        when(flags.boolVariation(eq(FLAG), any(LDContext.class), anyBoolean())).thenReturn(true);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void individualHeaderPreservesIdentitiesVersionAndNameOnlyProjection() throws Exception {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data()));
        request("3").andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.applicant_account_id").value("3"))
            .andExpect(jsonPath("$.respondent_account_id").value("101"))
            .andExpect(jsonPath("$.applicant_account_party_id").value("2"))
            .andExpect(jsonPath("$.party_id").value("4"))
            .andExpect(jsonPath("$.applicant_account_number").value("SYNTH-A"))
            .andExpect(jsonPath("$.business_unit_id").value(1)).andExpect(jsonPath("$.version").value(7))
            .andExpect(jsonPath("$.has_outstanding_case_hearing").value(false))
            .andExpect(jsonPath("$.awaiting_payout").value(12.75)).andExpect(jsonPath("$.payment_hold").value(true))
            .andExpect(jsonPath("$.party_details.individual_details.title").doesNotExist())
            .andExpect(jsonPath("$.party_details.party_id").doesNotExist());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void organisationNonCreditorOmitsPayoutAndIndividualDetails() throws Exception {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data().toBuilder().organisation(true)
            .organisationName("Synthetic organisation").accountStatus("C").isCreditor(false).build()));
        request("3").andExpect(status().isOk()).andExpect(jsonPath("$.payment_hold").doesNotExist())
            .andExpect(jsonPath("$.awaiting_payout").doesNotExist())
            .andExpect(jsonPath("$.party_details.individual_details").doesNotExist())
            .andExpect(jsonPath("$.party_details.organisation_details.organisation_name")
                .value("Synthetic organisation"))
            .andExpect(jsonPath("$.account_status_reference.account_status_display_name").value("Completed"));
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void acceptsMaximumBigintAsStringWithoutPrecisionLoss() throws Exception {
        when(repository.findByAccountId(Long.MAX_VALUE))
            .thenReturn(List.of(data().toBuilder().applicantAccountId(Long.MAX_VALUE).build()));
        request("9223372036854775807").andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_id").value("9223372036854775807"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "+1", "01", "1a", " 1", "1 ", "١", "9223372036854775808"})
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void malformedIdsAreSafe400WithoutDatabaseRead(String id) throws Exception {
        request(id).andExpect(status().isBadRequest())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(header().doesNotExist("ETag")).andExpect(jsonPath("$.applicant_account_id").doesNotExist());
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void unauthenticatedRequestIsDeniedWithoutDatabaseRead() throws Exception {
        mvc.perform(get("/applicant-accounts/3/header-summary")).andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void permissionDeniedDoesNotReadAccount() throws Exception {
        mvc.perform(get("/applicant-accounts/3/header-summary").with(authentication(
            DraftCasefileHttpFixture.token((short) 2))))
            .andExpect(status().isForbidden()).andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void disabledOrUnavailableFlagUsesFalseFallbackWithoutRead() throws Exception {
        when(flags.boolVariation(eq(FLAG), any(LDContext.class), eq(false))).thenReturn(false);
        request("3").andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Feature Disabled"))
            .andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void absentAssociationReturnsSafe404() throws Exception {
        when(repository.findByAccountId(3L)).thenReturn(List.of());
        request("3").andExpect(status().isNotFound()).andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.detail").value("Applicant account not found."));
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void conflictingAssociationsReturnSafe500() throws Exception {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data(), data()));
        request("3").andExpect(status().isInternalServerError()).andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.detail").value("An unexpected error occurred while processing your request"));
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void unavailableDatabaseReturns503() throws Exception {
        when(repository.findByAccountId(3L)).thenThrow(new DataAccessResourceFailureException("PRIVATE_CONNECTION"));
        request("3").andExpect(status().isServiceUnavailable()).andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.detail").value("Opal database is currently unavailable"));
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void unavailableTransactionReturns503BeforeRead() throws Exception {
        doThrow(new CannotCreateTransactionException("PRIVATE_CONNECTION"))
            .when(transactionManager).getTransaction(any());
        request("3").andExpect(status().isServiceUnavailable()).andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void missingCreditorBehindStoredAssociationIs404() throws Exception {
        when(repository.findByAccountId(3L)).thenReturn(List.of(data().toBuilder().applicantAccountId(null)
            .accountExists(false).build()));
        request("3").andExpect(status().isNotFound()).andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.detail").value("Applicant account not found."));
    }

    private ResultActions request(String id) throws Exception {
        return mvc.perform(get("/applicant-accounts/{id}/header-summary", id)
            .with(authentication(DraftCasefileHttpFixture.token((short) 2,
                MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))));
    }

    private static ApplicantAccountHeaderData data() {
        return ApplicantAccountHeaderData.builder().accountExists(true).applicantAccountId(3L).respondentAccountId(101L)
            .applicantAccountPartyId(2L).partyId(4L).accountNumber("SYNTH-A").businessUnitId((short) 1)
            .versionNumber(7L).accountStatus("L").organisation(false).forenames("Synthetic").surname("Applicant")
            .isCreditor(true).awaitingPayout(new BigDecimal("12.75")).paymentHold(true).build();
    }
}
