package uk.gov.hmcts.opal.controllers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;
import uk.gov.hmcts.opal.repository.ApplicantRelationshipRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.context.jdbc.Sql.ExecutionPhase.AFTER_TEST_METHOD;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql({"/draft-casefile/reference-fixtures.sql", "/applicant-account/fixtures.sql"})
@Sql(scripts = {"/applicant-account/cleanup.sql", "/draft-casefile/reference-cleanup.sql"},
    executionPhase = AFTER_TEST_METHOD)
class ApplicantAccountGetIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private OpenApiSchemaValidator schemas;
    @MockitoSpyBean
    private PlatformTransactionManager transactions;
    @MockitoBean
    private FeatureToggleApi flags;
    @MockitoBean
    private LoggingService logging;
    @MockitoSpyBean
    private ApplicantRelationshipRepository relationships;
    @MockitoSpyBean
    private ApplicantAccountRepository accounts;

    @BeforeEach
    void enableFeature() {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
        clearInvocations(relationships, accounts, logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void disabledFlagAndDeniedViewerDoNotRequireATransactionConnection() throws Exception {
        doThrow(new CannotCreateTransactionException("Synthetic connection unavailable"))
            .when(transactions).getTransaction(any());
        try {
            when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
            mvc.perform(request(6L)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.title").value("Feature Disabled"));
            when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
            mvc.perform(request(11L)).andExpect(status().isForbidden());
            mvc.perform(request(6L)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/database-unavailable"));
            verifyNoInteractions(relationships, accounts, logging);
        } finally {
            doCallRealMethod().when(transactions).getTransaction(any());
        }
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void returnsDistinctIdsOrderedAliasesAndAnEtagWithoutLeakingBanking() throws Exception {
        var before = jdbc.queryForMap("select * from creditor_accounts where creditor_account_id = 700002");
        var result = mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.respondent_account_id").value("101"))
            .andExpect(jsonPath("$.version").value(7))
            .andExpect(jsonPath("$.applicant_account_party.applicant_account_id").value("700002"))
            .andExpect(jsonPath("$.applicant_account_party.applicant_account_party_id").value("700003"))
            .andExpect(jsonPath("$.applicant_account_party.party_id").value("700001"))
            .andExpect(jsonPath("$.applicant_account_party.aliases[0].alias_id").value("700005"))
            .andExpect(jsonPath("$.applicant_account_party.aliases[1].sequence_number").value(2))
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.uk_bank_details").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.non_uk_bank_details").doesNotHaveJsonPath())
            .andReturn();
        assertContract(result.getResponse().getContentAsByteArray());
        assertThat(jdbc.queryForMap("select * from creditor_accounts where creditor_account_id = 700002"))
            .isEqualTo(before);
        verify(logging).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void returnsBothAliasShapesAcceptedByPublicationForAnIndividualApplicant() throws Exception {
        jdbc.execute("""
            CALL public.p_insert_party_aliases(700001, '[
              {"sequence_number":5,"organisation_name":"Synthetic alias organisation"},
              {"sequence_number":3,"forenames":"Synthetic published","surname":"Alias"}
            ]'::json)
            """);
        var organisationAliasId = jdbc.queryForObject(
            "select alias_id from aliases where party_id = 700001 and sequence_number = 5", Long.class);
        var individualAliasId = jdbc.queryForObject(
            "select alias_id from aliases where party_id = 700001 and sequence_number = 3", Long.class);

        var result = mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.aliases.length()").value(4))
            .andExpect(jsonPath("$.applicant_account_party.aliases[0].alias_id").value("700005"))
            .andExpect(jsonPath("$.applicant_account_party.aliases[1].alias_id").value("700004"))
            .andExpect(jsonPath("$.applicant_account_party.aliases[2].alias_id").value(individualAliasId.toString()))
            .andExpect(jsonPath("$.applicant_account_party.aliases[2].sequence_number").value(3))
            .andExpect(jsonPath("$.applicant_account_party.aliases[2].forenames").value("Synthetic published"))
            .andExpect(jsonPath("$.applicant_account_party.aliases[2].surname").value("Alias"))
            .andExpect(jsonPath("$.applicant_account_party.aliases[2].organisation_name").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.aliases[3].alias_id").value(organisationAliasId.toString()))
            .andExpect(jsonPath("$.applicant_account_party.aliases[3].sequence_number").value(5))
            .andExpect(jsonPath("$.applicant_account_party.aliases[3].organisation_name")
                .value("Synthetic alias organisation"))
            .andExpect(jsonPath("$.applicant_account_party.aliases[3].forenames").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.aliases[3].surname").doesNotHaveJsonPath())
            .andReturn();
        assertContract(result.getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void returnsUkBankingOnlyWithTheExistingPermissionInTheOwningUnit() throws Exception {
        var result = mvc.perform(request(6L, 11L))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").value("UK Bank"))
            .andExpect(jsonPath("$.applicant_account_party.uk_bank_details.sort_code").value("112233"))
            .andExpect(jsonPath("$.applicant_account_party.non_uk_bank_details").doesNotHaveJsonPath()).andReturn();
        assertContract(result.getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void returnsNoneWithoutEitherDetailsObjectWhenNoBankingIsPopulated() throws Exception {
        jdbc.update("""
            update creditor_accounts set bank_account_name = null, bank_sort_code = null,
            bank_account_number = null, bank_account_reference = null, non_uk_bank_detail = '{}'
            where creditor_account_id = 700002
            """);
        var result = mvc.perform(request(6L, 11L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").value("None or not applicable"))
            .andExpect(jsonPath("$.applicant_account_party.uk_bank_details").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.non_uk_bank_details").doesNotHaveJsonPath()).andReturn();
        assertContract(result.getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void doesNotSubstituteZeroForAnUnavailableVersion() throws Exception {
        jdbc.update("update creditor_accounts set version_number = null where creditor_account_id = 700002");
        mvc.perform(request(6L)).andExpect(status().isConflict())
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/applicant-version-unavailable"));
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void unauthenticatedRequestIsRejectedBeforePersistence() throws Exception {
        mvc.perform(get("/applicant-accounts/700002")).andExpect(status().isUnauthorized());
        verifyNoInteractions(relationships, accounts, logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void nonUkBankingTakesPrecedenceAndSuppressesTheStoredUkObject() throws Exception {
        jdbc.update("""
            update creditor_accounts set non_uk_bank_detail =
            '{"account_name":"Synthetic holder","payment_reference":"Synthetic ref","iban":"SYNTHETIC"}'
            where creditor_account_id = 700002
            """);
        var result = mvc.perform(request(6L, 11L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").value("Non-UK Bank"))
            .andExpect(jsonPath("$.applicant_account_party.non_uk_bank_details.iban").value("SYNTHETIC"))
            .andExpect(jsonPath("$.applicant_account_party.uk_bank_details").doesNotHaveJsonPath()).andReturn();
        assertContract(result.getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void organisationOmitsIndividualOnlyFieldsAndProducesNoPersonalProcessingEvent() throws Exception {
        jdbc.update("""
            update parties set organisation = true, organisation_name = 'Synthetic organisation',
            foreign_authority_reference = 'FA123' where party_id = 700001
            """);
        var result = mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.party_details.organisation_details."
                + "foreign_authority_reference")
                .value("FA123"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.aliases").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.third_party_details").doesNotHaveJsonPath()).andReturn();
        assertContract(result.getResponse().getContentAsByteArray());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void rejectsConflictingAssociationsWithASafe500() throws Exception {
        jdbc.update("""
            insert into respondent_account_parties
            (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
            values (700007, 101, 700002, 'Applicant')
            """);
        mvc.perform(request(6L)).andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/internal-server-error"));
        verifyNoInteractions(accounts, logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void disabledAndUnavailableFlagsReturnTheSharedProblemBeforeReadingAccounts() throws Exception {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
        mvc.perform(request(6L)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.title").value("Feature Disabled"))
            .andExpect(jsonPath("$.detail").value("The requested feature is not currently available"))
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/feature-disabled"))
            .andExpect(jsonPath("$.retriable").value(false))
            .andExpect(jsonPath("$.operation_id").isNotEmpty());
        verifyNoInteractions(relationships, accounts, logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void deniedUserHasNoAccountReadOrSuccessfulProcessing() throws Exception {
        mvc.perform(request(11L)).andExpect(status().isForbidden());
        verifyNoInteractions(relationships, accounts, logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void databaseFailureReturns503WithoutSuccessfulProcessing() throws Exception {
        doThrow(new DataAccessResourceFailureException("Synthetic failure"))
            .when(relationships).findApplicants(700002L);
        mvc.perform(request(6L)).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void loggingTransportFailurePreservesTheSuccessfulResponse() throws Exception {
        when(logging.personalDataAccessLogAsync(any())).thenReturn(false);
        mvc.perform(request(6L)).andExpect(status().isOk());
        when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE"));
        mvc.perform(request(6L)).andExpect(status().isOk());
        verify(logging, times(2)).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void rollbackSuppressesTheConsultationEvent() {
        // Hold the service's transaction open around MockMvc using its real authenticated request context.
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            try {
                mvc.perform(request(6L)).andExpect(status().isOk());
                verifyNoInteractions(logging);
                transaction.setRollbackOnly();
            } catch (Exception exception) {
                throw new IllegalStateException("Synthetic request failed", exception);
            }
        });
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void missingAssociationReturns404AndDoesNotSelectOtherAssociationTypes() throws Exception {
        jdbc.update("update respondent_account_parties set association_type = 'Respondent' "
            + "where respondent_account_party_id = 700003");
        mvc.perform(request(6L)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.detail").value("The requested entity could not be found"));
        verifyNoInteractions(accounts, logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void rejectsInvalidPathIdsWithoutReadingAccounts() throws Exception {
        mvc.perform(get("/applicant-accounts/0").with(authenticationToken(6L)))
            .andExpect(status().isBadRequest());
        mvc.perform(get("/applicant-accounts/not-a-number").with(authenticationToken(6L)))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(relationships, accounts, logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void rejectsIncompleteNonUkBankingWithoutReturningOrLoggingSuccessfulProcessing() throws Exception {
        jdbc.update("update creditor_accounts set non_uk_bank_detail = '{\"iban\":\"SYNTHETIC\"}' "
            + "where creditor_account_id = 700002");
        mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotHaveJsonPath());
        clearInvocations(logging);
        mvc.perform(request(6L, 11L)).andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/internal-server-error"))
            .andExpect(jsonPath("$.detail").value("An unexpected error occurred while processing your request"))
            .andExpect(jsonPath("$.applicant_account_party").doesNotExist());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void rejectsIncompleteUkBankingWithoutReturningOrLoggingSuccessfulProcessing() throws Exception {
        jdbc.update("update creditor_accounts set bank_sort_code = null where creditor_account_id = 700002");
        mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotHaveJsonPath());
        clearInvocations(logging);
        mvc.perform(request(6L, 11L)).andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/internal-server-error"))
            .andExpect(jsonPath("$.applicant_account_party").doesNotExist());
        verifyNoInteractions(logging);
    }

    private void assertContract(byte[] body) {
        schemas.validate("ApplicantAccountGetResponse", body);
    }

    private static MockHttpServletRequestBuilder request(Long... permissionIds) {
        return get("/applicant-accounts/700002").with(authenticationToken(permissionIds));
    }

    private static org.springframework.test.web.servlet.request.RequestPostProcessor authenticationToken(
        Long... permissionIds
    ) {
        Set<Permission> permissions = Arrays.stream(permissionIds)
            .map(id -> new Permission(id, "Synthetic permission")).collect(Collectors.toSet());
        var state = UserStateV2.builder().userId(123L).name("Synthetic User")
            .domains(Map.of(Domain.MAINTENANCE, new DomainBusinessUnitUsers(
                List.of(new BusinessUnitUser("SYNTHETIC", (short) 1, permissions))))).build();
        Jwt jwt = Jwt.withTokenValue("synthetic-test-token").header("alg", "none")
            .claim("sub", "synthetic-user").build();
        return authentication(new OpalJwtAuthenticationToken(state, Domain.MAINTENANCE, jwt, List.of(), null));
    }
}
