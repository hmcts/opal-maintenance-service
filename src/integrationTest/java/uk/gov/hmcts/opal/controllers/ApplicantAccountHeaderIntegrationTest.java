package uk.gov.hmcts.opal.controllers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;
import uk.gov.hmcts.opal.config.ApplicantAccountHeaderConfiguration;
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.ApplicantAccountHeaderDataSource;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real HTTP, security and transaction flow; the database projection is mocked by caller decision. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ApplicantAccountHeaderIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private OpenApiSchemaValidator schemas;
    @MockitoBean
    private ApplicantAccountHeaderDataSource source;
    @MockitoBean
    private FeatureToggleApi flags;
    @MockitoBean
    private LoggingService logging;
    @MockitoSpyBean
    private PlatformTransactionManager transactions;

    @BeforeEach
    void setup() {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
        when(source.findApplicants(101L)).thenReturn(List.of(data(false, true, "L", true, 7L)));
    }

    @AfterEach
    void neverCallsLoggingService() {
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void returnsHeaderWithExactNamesStatusIdentitiesAndEtag() throws Exception {
        var result = mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.applicant_account_id").value("101"))
            .andExpect(jsonPath("$.respondent_account_id").value("201"))
            .andExpect(jsonPath("$.applicant_account_party_id").value("301"))
            .andExpect(jsonPath("$.party_id").value("401"))
            .andExpect(jsonPath("$.account_number").value("SYNTHETIC101"))
            .andExpect(jsonPath("$.business_unit_id").value(44))
            .andExpect(jsonPath("$.version").value(7))
            .andExpect(jsonPath("$.account_status_reference.account_status_code").value("L"))
            .andExpect(jsonPath("$.account_status_reference.account_status_display_name").value("Live"))
            .andExpect(jsonPath("$.party_details.individual_details.forenames").value("Synthetic"))
            .andExpect(jsonPath("$.party_details.individual_details.title").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.party_details.organisation_details").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.has_outstanding_case_hearing").value(false))
            .andExpect(jsonPath("$.awaiting_payout").value(12.75))
            .andExpect(jsonPath("$.payment_hold").value(true)).andReturn();
        schemas.validate("ApplicantAccountHeaderSummaryResponse", result.getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void returnsSurnameOnlyIndividualHeaderWithoutInventingForenames() throws Exception {
        when(source.findApplicants(101L)).thenReturn(List.of(new ApplicantAccountHeaderData(
            101L, 201L, 301L, 401L, "SYNTHETIC101", (short) 44, 7L,
            false, null, null, "Applicant", null, "L", true, new BigDecimal("12.75"), true)));

        var result = mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.applicant_account_id").value("101"))
            .andExpect(jsonPath("$.version").value(7))
            .andExpect(jsonPath("$.party_details.individual_details.surname").value("Applicant"))
            .andExpect(jsonPath("$.party_details.individual_details.forenames").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.party_details.organisation_details").doesNotHaveJsonPath())
            .andReturn();
        schemas.validate("ApplicantAccountHeaderSummaryResponse", result.getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void organisationAndNonCreditorOmitInapplicableFields() throws Exception {
        when(source.findApplicants(101L)).thenReturn(List.of(data(true, false, "C", null, 7L)));
        var result = mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.party_details.organisation").value(true))
            .andExpect(jsonPath("$.party_details.organisation_details.organisation_name")
                .value("Synthetic organisation"))
            .andExpect(jsonPath("$.party_details.individual_details").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.awaiting_payout").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.payment_hold").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.account_status_reference.account_status_display_name").value("Completed"))
            .andReturn();
        schemas.validate("ApplicantAccountHeaderSummaryResponse", result.getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void returnsFalseStoredHoldAndUsesReadOnlyTransaction() throws Exception {
        when(source.findApplicants(101L)).thenAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            return List.of(data(false, true, "L", false, 7L));
        });
        mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.payment_hold").value(false));
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void disabledOrUnavailableFlagReturnsExactSharedProblemBeforeTransaction() throws Exception {
        for (boolean unavailable : List.of(false, true)) {
            if (unavailable) {
                reset(flags);
            } else {
                when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
            }
            mvc.perform(request(6L)).andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
                .andExpect(header().doesNotExist("ETag"))
                .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/feature-disabled"))
                .andExpect(jsonPath("$.title").value("Feature Disabled"))
                .andExpect(jsonPath("$.detail").value("The requested feature is not currently available"))
                .andExpect(jsonPath("$.retriable").value(false))
                .andExpect(jsonPath("$.operation_id").isNotEmpty());
        }
        verifyNoInteractions(source);
        verify(transactions, never()).getTransaction(any());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void deniedUserNeverReadsAccountOrStartsTransaction() throws Exception {
        mvc.perform(request(11L)).andExpect(status().isForbidden())
            .andExpect(header().doesNotExist("ETag"));
        verifyNoInteractions(source);
        verify(transactions, never()).getTransaction(any());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void unauthenticatedRequestReturns401() throws Exception {
        mvc.perform(get("/applicant-accounts/101/header-summary")).andExpect(status().isUnauthorized());
        verifyNoInteractions(source);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void invalidPathIdentifiersReturn400WithoutDataAccess() throws Exception {
        for (String id : List.of("0", "-1", "invalid", "9223372036854775808")) {
            mvc.perform(request(6L).with(request -> {
                request.setRequestURI("/applicant-accounts/" + id + "/header-summary");
                return request;
            })).andExpect(status().isBadRequest()).andExpect(header().doesNotExist("ETag"));
        }
        verifyNoInteractions(source);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void missingAssociationReturnsExactShared404() throws Exception {
        when(source.findApplicants(101L)).thenReturn(List.of());
        mvc.perform(request(6L)).andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/entity-not-found"))
            .andExpect(jsonPath("$.title").value("Entity Not Found"))
            .andExpect(jsonPath("$.detail").value("The requested entity could not be found"))
            .andExpect(jsonPath("$.reason").value("Applicant account not found"))
            .andExpect(jsonPath("$.retriable").value(false))
            .andExpect(jsonPath("$.operation_id").isNotEmpty());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void ambiguousAssociationsReturnSafe500WithoutEtag() throws Exception {
        var row = data(false, true, "L", false, 7L);
        when(source.findApplicants(101L)).thenReturn(List.of(row, row));
        mvc.perform(request(6L)).andExpect(status().isInternalServerError())
            .andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/internal-server-error"))
            .andExpect(jsonPath("$.detail").value("An unexpected error occurred while processing your request"))
            .andExpect(jsonPath("$.applicant_account_id").doesNotHaveJsonPath());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void invalidStoredHeaderNeverExposesPrivateMappingDiagnostics() throws Exception {
        when(source.findApplicants(101L)).thenReturn(List.of(data(false, true, "SYNTHETIC_PRIVATE", false, 7L)));
        var result = mvc.perform(request(6L)).andExpect(status().isInternalServerError())
            .andExpect(header().doesNotExist("ETag")).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("SYNTHETIC_PRIVATE");
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void missingOrNegativeVersionReturns409WithoutInventingEtag() throws Exception {
        for (Long version : Arrays.asList(null, -1L)) {
            when(source.findApplicants(101L)).thenReturn(List.of(data(false, true, "L", false, version)));
            mvc.perform(request(6L)).andExpect(status().isConflict())
                .andExpect(header().doesNotExist("ETag"))
                .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/applicant-version-unavailable"));
        }
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void databaseFailureReturnsShared503() throws Exception {
        when(source.findApplicants(101L)).thenThrow(new DataAccessResourceFailureException("SYNTHETIC_PRIVATE"));
        mvc.perform(request(6L)).andExpect(status().isServiceUnavailable())
            .andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/database-unavailable"))
            .andExpect(jsonPath("$.detail").value("Opal database is currently unavailable"));
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void missingProductionAdapterReturns503() throws Exception {
        var unavailable = new ApplicantAccountHeaderConfiguration().applicantAccountHeaderDataSource();
        when(source.findApplicants(101L)).thenAnswer(invocation -> unavailable.findApplicants(101L));
        mvc.perform(request(6L)).andExpect(status().isServiceUnavailable())
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/database-unavailable"));
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void transactionAcquisitionFailureReturns503() throws Exception {
        doThrow(new CannotCreateTransactionException("SYNTHETIC_PRIVATE")).when(transactions).getTransaction(any());
        mvc.perform(request(6L)).andExpect(status().isServiceUnavailable())
            .andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/database-unavailable"));
    }

    private static MockHttpServletRequestBuilder request(Long... ids) {
        Set<Permission> permissions = Arrays.stream(ids)
            .map(id -> new Permission(id, "Synthetic permission")).collect(Collectors.toSet());
        var state = UserStateV2.builder().userId(123L).name("Synthetic User")
            .domains(Map.of(Domain.MAINTENANCE, new DomainBusinessUnitUsers(
                List.of(new BusinessUnitUser("SYNTHETIC", (short) 1, permissions))))).build();
        var jwt = Jwt.withTokenValue("synthetic-test-token").header("alg", "none")
            .claim("sub", "synthetic-user").build();
        return get("/applicant-accounts/101/header-summary").with(authentication(
            new OpalJwtAuthenticationToken(state, Domain.MAINTENANCE, jwt, List.of(), null)));
    }

    private static ApplicantAccountHeaderData data(boolean organisation, boolean creditor, String status,
                                                   Boolean hold, Long version) {
        return new ApplicantAccountHeaderData(101L, 201L, 301L, 401L, "SYNTHETIC101", (short) 44, version,
            organisation, null, organisation ? null : "Synthetic", organisation ? null : "Applicant",
            organisation ? "Synthetic organisation" : null, status, creditor,
            creditor ? new BigDecimal("12.75") : null, hold);
    }
}
