package uk.gov.hmcts.opal.controllers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountUpdatePolicy;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;
import uk.gov.hmcts.opal.config.ApplicantAccountUpdateConfiguration;
import uk.gov.hmcts.opal.dto.ApplicantAccountEdit;
import uk.gov.hmcts.opal.dto.ApplicantAccountUpdateResult;
import uk.gov.hmcts.opal.dto.ApplicantAccountUpdateState;
import uk.gov.hmcts.opal.entity.ApplicantAliasEntity;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantPartyEntity;
import uk.gov.hmcts.opal.entity.ApplicantRelationshipEntity;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingCategory;
import uk.gov.hmcts.opal.logging.integration.dto.PersonalDataProcessingLogDetails;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.repository.ApplicantAccountUpdateDataSource;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Controller, generated contract, security, service and transactions are real; persistence/policy are mocked. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ApplicantAccountUpdateIntegrationTest extends BaseIntegrationTest {
    private static final String FORM = """
        {"applicantDetails":{"party_details":{"organisation":false,"individual_details":{
        "surname":"Saved","restrict_personal_information":false}},
        "address":{"address_line_1":"Synthetic address","country_id":1},"aliases":[]}}
        """;

    @Autowired
    private MockMvc mvc;
    @Autowired
    private OpenApiSchemaValidator schemas;
    @MockitoBean
    private ApplicantAccountUpdateDataSource source;
    @MockitoBean
    private ApplicantAccountUpdatePolicy policy;
    @MockitoBean
    private FeatureToggleApi flags;
    @MockitoBean
    private LoggingService logging;

    @BeforeEach
    void setup() {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
        when(source.lockApplicants(101L)).thenReturn(List.of(state("Original")));
        when(source.save(any(), any(), any(), any()))
            .thenReturn(new ApplicantAccountUpdateResult(state("Saved"), Set.of(401L), Set.of()));
        when(source.incrementVersion(101L, 7L)).thenReturn(8L);
        when(logging.personalDataAccessLogAsync(any())).thenReturn(true);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void savesThroughControllerServiceMapperAndAuditBoundary() throws Exception {
        var response = mvc.perform(request(7L, (short) 44, "\"7\"", FORM))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"8\""))
            .andExpect(jsonPath("$.respondent_account_id").value("201"))
            .andExpect(jsonPath("$.version").value(8))
            .andExpect(jsonPath("$.applicant_account_party.applicant_account_id").value("101"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.surname").value("Saved"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.forenames").doesNotExist())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotExist()).andReturn();
        schemas.validate("ApplicantAccountGetResponse", response.getResponse().getContentAsByteArray());
        var order = inOrder(source);
        order.verify(source).lockApplicants(101L);
        order.verify(source).initialiseAudit(any(), any());
        order.verify(source).save(any(), any(), any(), any());
        order.verify(source).flush();
        order.verify(source).finaliseAudit(any(), any());
        order.verify(source).incrementVersion(101L, 7L);
        var edit = org.mockito.ArgumentCaptor.forClass(ApplicantAccountEdit.class);
        verify(source).save(any(), edit.capture(), any(), any());
        assertThat(edit.getValue().partyDetails().individualDetails().surname()).isEqualTo("Saved");
        assertThat(edit.getValue().address().addressLine1()).isEqualTo("Synthetic address");
        var event = org.mockito.ArgumentCaptor.forClass(PersonalDataProcessingLogDetails.class);
        verify(logging).personalDataAccessLogAsync(event.capture());
        assertThat(event.getValue().getCategory()).isEqualTo(PersonalDataProcessingCategory.ALTERATION);
        assertThat(event.getValue().getBusinessIdentifier()).isEqualTo("Amend Applicant Details");
        assertThat(event.getValue().getIndividuals()).hasSize(1);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rejectsStaleVersionWithoutAuditOrLogging() throws Exception {
        mvc.perform(request(7L, (short) 44, "\"6\"", FORM)).andExpect(status().isConflict());
        verify(source, org.mockito.Mockito.never()).initialiseAudit(any(), any());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rejectsMaintenancePermissionInAnotherBusinessUnit() throws Exception {
        mvc.perform(request(7L, (short) 45, "\"7\"", FORM)).andExpect(status().isForbidden());
        verifyNoInteractions(policy, logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rejectsReadOnlyPermission() throws Exception {
        mvc.perform(request(6L, (short) 44, "\"7\"", FORM)).andExpect(status().isForbidden());
        verifyNoInteractions(policy, logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void disabledFlagDoesNotReadDatabase() throws Exception {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isNotFound());
        verifyNoInteractions(source, policy, logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rejectsInvalidHeaderAndServerFields() throws Exception {
        mvc.perform(request(7L, (short) 44, "7", FORM)).andExpect(status().isBadRequest());
        mvc.perform(request(7L, (short) 44, "\"7\"",
            FORM.replace("\"applicantDetails\":{", "\"applicantDetails\":{\"account_number\":\"changed\",")))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(source, policy, logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void auditFailureDoesNotAdvanceVersionOrPublish() throws Exception {
        doThrow(new IllegalStateException("Synthetic audit failure")).when(source).finaliseAudit(any(), any());
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isInternalServerError());
        verify(source, org.mockito.Mockito.never()).incrementVersion(any(), org.mockito.ArgumentMatchers.anyLong());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void loggingTransportFailurePreservesSuccessfulSave() throws Exception {
        when(logging.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("Synthetic transport"));
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isOk());
        verify(source).incrementVersion(101L, 7L);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void missingDatabaseAdapterReturns503() throws Exception {
        var unavailable = new ApplicantAccountUpdateConfiguration().applicantAccountUpdateDataSource();
        when(source.lockApplicants(101L)).thenAnswer(invocation -> unavailable.lockApplicants(101L));
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void unresolvedPolicyCannotPermitAnUpdate() throws Exception {
        when(policy.authoriseAndValidate(any(), any(), any()))
            .thenThrow(new DataAccessResourceFailureException("Policy unavailable"));
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isServiceUnavailable());
        verify(source, org.mockito.Mockito.never()).initialiseAudit(any(), any());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void policyDenialDoesNotPartiallySaveForm() throws Exception {
        when(policy.authoriseAndValidate(any(), any(), any())).thenThrow(new AccessDeniedException("Denied"));
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isForbidden());
        verify(source, org.mockito.Mockito.never()).save(any(), any(), any(), any());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void returnsDatabaseAllocatedAliasIdentity() throws Exception {
        var saved = state("Saved");
        var alias = ApplicantAliasEntity.builder().id(501L).partyId(401L).sequenceNumber(1)
            .organisationName("Synthetic alias").build();
        when(source.save(any(), any(), any(), any())).thenReturn(new ApplicantAccountUpdateResult(
            new ApplicantAccountUpdateState(saved.account(), saved.relationship(), List.of(alias)),
            Set.of(401L), Set.of()));
        String form = FORM.replace("\"aliases\":[]",
            "\"aliases\":[{\"sequence_number\":1,\"organisation_name\":\"Synthetic alias\"}]");
        mvc.perform(request(7L, (short) 44, "\"7\"", form)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.aliases[0].alias_id").value("501"))
            .andExpect(jsonPath("$.applicant_account_party.aliases[0].sequence_number").value(1));
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rejectsAliasFromAnotherApplicantBeforeAudit() throws Exception {
        String form = FORM.replace("\"aliases\":[]",
            "\"aliases\":[{\"alias_id\":\"999\",\"sequence_number\":1,\"organisation_name\":\"Synthetic\"}]");
        mvc.perform(request(7L, (short) 44, "\"7\"", form)).andExpect(status().isBadRequest());
        verify(source, org.mockito.Mockito.never()).initialiseAudit(any(), any());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void supportsOrganisationWithoutIndividualBranch() throws Exception {
        var current = state("Original");
        var organisation = current.account().getParty().toBuilder().organisation(true)
            .organisationName("Synthetic organisation").foreignAuthorityReference("SYNTHETIC-REF").build();
        var stored = new ApplicantAccountUpdateState(current.account().toBuilder().party(organisation).build(),
            current.relationship(), List.of());
        when(source.lockApplicants(101L)).thenReturn(List.of(stored));
        when(source.save(any(), any(), any(), any()))
            .thenReturn(new ApplicantAccountUpdateResult(stored, Set.of(), Set.of()));
        String form = """
            {"applicantDetails":{"party_details":{"organisation":true,"organisation_details":{
            "organisation_name":"Synthetic organisation","foreign_authority_reference":"SYNTHETIC-REF"}},
            "address":{"address_line_1":"Synthetic address","country_id":1}}}
            """;
        mvc.perform(request(7L, (short) 44, "\"7\"", form)).andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.party_details.organisation").value(true))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details").doesNotExist());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void noChangedSubjectsProducesNoAlterationCall() throws Exception {
        when(source.save(any(), any(), any(), any()))
            .thenReturn(new ApplicantAccountUpdateResult(state("Original"), Set.of(), Set.of()));
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isOk());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void commitPreparationFailureDoesNotPublishAlteration() throws Exception {
        when(source.save(any(), any(), any(), any())).thenAnswer(invocation -> {
            org.springframework.transaction.support.TransactionSynchronizationManager.registerSynchronization(
                new org.springframework.transaction.support.TransactionSynchronization() {
                    @Override
                    public void beforeCommit(boolean readOnly) {
                        throw new DataAccessResourceFailureException("Synthetic commit failure");
                    }
                });
            return new ApplicantAccountUpdateResult(state("Saved"), Set.of(401L), Set.of());
        });
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isServiceUnavailable());
        verifyNoInteractions(logging);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void missingAssociationReturns404AndConflictingAssociationsReturn500() throws Exception {
        when(source.lockApplicants(101L)).thenReturn(List.of());
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isNotFound());
        when(source.lockApplicants(101L)).thenReturn(List.of(state("Original"), state("Original")));
        mvc.perform(request(7L, (short) 44, "\"7\"", FORM)).andExpect(status().isInternalServerError());
        verifyNoInteractions(logging, policy);
    }

    private static MockHttpServletRequestBuilder request(long permission, short businessUnit, String version,
                                                         String form) {
        var state = UserStateV2.builder().userId(123L).name("Synthetic user")
            .domains(Map.of(Domain.MAINTENANCE, new DomainBusinessUnitUsers(List.of(
                new BusinessUnitUser("SYNTHETIC-USER", businessUnit,
                    Set.of(new Permission(permission, "Synthetic permission"))))))).build();
        var jwt = Jwt.withTokenValue("synthetic").header("alg", "none").claim("sub", "synthetic")
            .issuedAt(Instant.EPOCH).expiresAt(Instant.EPOCH.plusSeconds(60)).build();
        return patch("/applicant-accounts/101").contentType("application/json").header("If-Match", version)
            .content(form).with(authentication(new OpalJwtAuthenticationToken(
                state, Domain.MAINTENANCE, jwt, List.of(), null)));
    }

    private static ApplicantAccountUpdateState state(String surname) {
        var party = ApplicantPartyEntity.builder().id(401L).organisation(false).surname(surname)
            .restrictPersonalInformation(false).addressLine1("Synthetic address").countryId(1L).build();
        var account = ApplicantCreditorEntity.builder().id(101L).businessUnitId((short) 44)
            .accountNumber("SYNTHETIC101").versionNumber(7L).party(party).build();
        var relationship = ApplicantRelationshipEntity.builder().id(301L).respondentAccountId(201L)
            .associatedAccountId(101L).associationType("Applicant").build();
        return new ApplicantAccountUpdateState(account, relationship, List.of());
    }
}
