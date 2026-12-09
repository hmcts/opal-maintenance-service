package uk.gov.hmcts.opal.controllers;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.common.launchdarkly.service.FeatureToggleApi;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;
import uk.gov.hmcts.opal.dto.ApplicantAccountAtAGlanceData;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantPartyEntity;
import uk.gov.hmcts.opal.event.ApplicantAccountAtAGlancePersonalDataEvent;
import uk.gov.hmcts.opal.logging.ApplicantAccountAtAGlanceAudit;
import uk.gov.hmcts.opal.repository.ApplicantAccountAtAGlanceDataSource;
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
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real HTTP/service/transaction boundary with persistence and external audit adapters mocked. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class ApplicantAccountAtAGlanceIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private MockMvc mvc;
    @Autowired
    private OpenApiSchemaValidator schemas;
    @MockitoSpyBean
    private PlatformTransactionManager transactions;
    @MockitoBean
    private ApplicantAccountAtAGlanceDataSource source;
    @MockitoBean
    private ApplicantAccountAtAGlanceAudit audit;
    @MockitoBean
    private FeatureToggleApi flags;

    @BeforeEach
    void setup() {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
        when(source.findApplicants(101L)).thenReturn(List.of(data(false, true, true)));
        when(audit.record(any())).thenReturn(true);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void returnsSummaryEtagAndBothReturnedIndividuals() throws Exception {
        var result = mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.respondent_account_id").value("201"))
            .andExpect(jsonPath("$.respondent_account_number").value("R201"))
            .andExpect(jsonPath("$.is_creditor").value(true))
            .andExpect(jsonPath("$.payout_status.payment_method").value("BACS payments"))
            .andExpect(jsonPath("$.payout_status.payment_hold").value(false))
            .andExpect(jsonPath("$.respondent_individual_details.age").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.respondent_individual_details.date_of_birth").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.contact_details").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotHaveJsonPath()).andReturn();
        schemas.validate("ApplicantAccountAtAGlanceResponse", result.getResponse().getContentAsByteArray());
        var event = ArgumentCaptor.forClass(ApplicantAccountAtAGlancePersonalDataEvent.class);
        verify(audit).record(event.capture());
        assertThat(event.getValue().partyIds()).containsExactlyInAnyOrder(401L, 501L);
        assertThat(event.getValue().userId()).isEqualTo(123L);
        assertThat(event.getValue().occurredAt()).isNotNull();
    }

    @ParameterizedTest
    @CsvSource({"true,false", "false,true", "true,true"})
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void returnsPublishedIndividualsWithoutForenames(boolean applicantMissing, boolean respondentMissing)
        throws Exception {
        var row = data(false, true, true);
        var applicant = row.applicant().toBuilder().party(row.applicant().getParty().toBuilder()
            .forenames(applicantMissing ? null : "Synthetic").build()).build();
        var respondent = row.respondent().toBuilder().forenames(respondentMissing ? null : "Synthetic").build();
        when(source.findApplicants(101L)).thenReturn(List.of(new ApplicantAccountAtAGlanceData(
            applicant, row.relationshipId(), row.respondentAccountId(), row.respondentAccountNumber(),
            respondent, row.creditor(), row.payByBacs())));

        var result = mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.surname")
                .value("Applicant"))
            .andExpect(jsonPath("$.respondent_individual_details.surname").value("Respondent"));
        String applicantForenames = "$.applicant_account_party.party_details.individual_details.forenames";
        String respondentForenames = "$.respondent_individual_details.forenames";
        result.andExpect(applicantMissing ? jsonPath(applicantForenames).doesNotHaveJsonPath()
            : jsonPath(applicantForenames).value("Synthetic"));
        result.andExpect(respondentMissing ? jsonPath(respondentForenames).doesNotHaveJsonPath()
            : jsonPath(respondentForenames).value("Synthetic"));
        schemas.validate("ApplicantAccountAtAGlanceResponse", result.andReturn().getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void organisationApplicantStillLogsTheRespondent() throws Exception {
        when(source.findApplicants(101L)).thenReturn(List.of(data(true, false, false)));
        mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.payout_status").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.party_details.organisation_details.organisation_name")
                .value("Synthetic organisation"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details").doesNotHaveJsonPath());
        var event = ArgumentCaptor.forClass(ApplicantAccountAtAGlancePersonalDataEvent.class);
        verify(audit).record(event.capture());
        assertThat(event.getValue().partyIds()).containsExactly(501L);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void chequeAndFixedHoldDefault() throws Exception {
        when(source.findApplicants(101L)).thenReturn(List.of(data(false, true, null)));
        mvc.perform(request(6L)).andExpect(status().isOk())
            .andExpect(jsonPath("$.payout_status.payment_method").value("Cheque payments"))
            .andExpect(jsonPath("$.payout_status.payment_hold").value(false));
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void disabledFlagDoesNotReadOrLog() throws Exception {
        when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
        mvc.perform(request(6L)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.title").value("Feature Disabled"));
        verifyNoInteractions(source, audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void unavailableFlagDoesNotReadOrLog() throws Exception {
        org.mockito.Mockito.reset(flags);
        mvc.perform(request(6L)).andExpect(status().isNotFound())
            .andExpect(jsonPath("$.title").value("Feature Disabled"));
        verifyNoInteractions(source, audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void deniedViewerDoesNotReadOrLog() throws Exception {
        mvc.perform(request(11L)).andExpect(status().isForbidden());
        verifyNoInteractions(source, audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void unauthenticatedDoesNotReadOrLog() throws Exception {
        mvc.perform(get("/applicant-accounts/101/at-a-glance")).andExpect(status().isUnauthorized());
        verifyNoInteractions(source, audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void invalidIdentifiersDoNotReadOrLog() throws Exception {
        for (String id : List.of("0", "-1", "invalid", "9223372036854775808")) {
            mvc.perform(request(6L).with(request -> {
                request.setRequestURI("/applicant-accounts/" + id + "/at-a-glance");
                return request;
            })).andExpect(status().isBadRequest());
        }
        verifyNoInteractions(source, audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void missingAssociationReturns404() throws Exception {
        when(source.findApplicants(101L)).thenReturn(List.of());
        mvc.perform(request(6L)).andExpect(status().isNotFound());
        verifyNoInteractions(audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void ambiguousAssociationsReturn500WithoutArbitrarySelection() throws Exception {
        when(source.findApplicants(101L)).thenReturn(List.of(data(false, true, true), data(false, false, false)));
        mvc.perform(request(6L)).andExpect(status().isInternalServerError());
        verifyNoInteractions(audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void databaseUnavailableReturns503() throws Exception {
        when(source.findApplicants(101L)).thenThrow(new DataAccessResourceFailureException("SYNTHETIC_PRIVATE"));
        var result = mvc.perform(request(6L)).andExpect(status().isServiceUnavailable()).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("SYNTHETIC_PRIVATE");
        verifyNoInteractions(audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void auditFalsePreservesSuccessfulResponse() throws Exception {
        when(audit.record(any())).thenReturn(false);
        mvc.perform(request(6L)).andExpect(status().isOk());
        verify(audit).record(any());
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void auditExceptionPreservesSuccessfulResponse() throws Exception {
        when(audit.record(any())).thenThrow(new IllegalStateException("SYNTHETIC_PRIVATE"));
        var result = mvc.perform(request(6L)).andExpect(status().isOk()).andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("SYNTHETIC_PRIVATE");
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void rollbackSuppressesAudit() {
        new TransactionTemplate(transactions).executeWithoutResult(transaction -> {
            try {
                mvc.perform(request(6L)).andExpect(status().isOk());
                verifyNoInteractions(audit);
                transaction.setRollbackOnly();
            } catch (Exception exception) {
                throw new IllegalStateException("Synthetic request failed", exception);
            }
        });
        verifyNoInteractions(audit);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void gateAndPermissionDoNotRequireTransactionAndAcquisitionFailureIs503() throws Exception {
        org.mockito.Mockito.doThrow(new org.springframework.transaction.CannotCreateTransactionException("Synthetic"))
            .when(transactions).getTransaction(any());
        try {
            when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(false);
            mvc.perform(request(6L)).andExpect(status().isNotFound());
            when(flags.isFeatureEnabled("release-1c-rm-account-details", false)).thenReturn(true);
            mvc.perform(request(11L)).andExpect(status().isForbidden());
            mvc.perform(request(6L)).andExpect(status().isServiceUnavailable());
            verifyNoInteractions(source, audit);
        } finally {
            org.mockito.Mockito.doCallRealMethod().when(transactions).getTransaction(any());
        }
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void unusableVersionAndInvalidStoredDataAreNotLogged() throws Exception {
        var row = data(false, true, true);
        when(source.findApplicants(101L)).thenReturn(List.of(new ApplicantAccountAtAGlanceData(
            row.applicant().toBuilder().versionNumber(null).build(), row.relationshipId(), row.respondentAccountId(),
            row.respondentAccountNumber(), row.respondent(), true, true)));
        mvc.perform(request(6L)).andExpect(status().isConflict());
        when(source.findApplicants(101L)).thenReturn(List.of(new ApplicantAccountAtAGlanceData(
            row.applicant(), row.relationshipId(), row.respondentAccountId(), row.respondentAccountNumber(),
            row.respondent().toBuilder().surname(null).build(), true, true)));
        mvc.perform(request(6L)).andExpect(status().isInternalServerError());
        verifyNoInteractions(audit);
    }

    private static MockHttpServletRequestBuilder request(Long... ids) {
        Set<Permission> permissions = Arrays.stream(ids)
            .map(id -> new Permission(id, "Synthetic permission")).collect(Collectors.toSet());
        var state = UserStateV2.builder().userId(123L).name("Synthetic User")
            .domains(Map.of(Domain.MAINTENANCE, new DomainBusinessUnitUsers(
                List.of(new BusinessUnitUser("SYNTHETIC", (short) 1, permissions))))).build();
        var jwt = Jwt.withTokenValue("synthetic-test-token").header("alg", "none")
            .claim("sub", "synthetic-user").build();
        return get("/applicant-accounts/101/at-a-glance").with(authentication(
            new OpalJwtAuthenticationToken(state, Domain.MAINTENANCE, jwt, List.of(), null)));
    }

    private static ApplicantAccountAtAGlanceData data(boolean organisation, boolean creditor, Boolean bacs) {
        var applicant = ApplicantPartyEntity.builder().id(401L).organisation(organisation)
            .organisationName("Synthetic organisation").forenames("Synthetic").surname("Applicant")
            .addressLine1("Synthetic address").countryId(1L).restrictionReason("SYNTHETIC_PRIVATE").build();
        var respondent = ApplicantPartyEntity.builder().id(501L).forenames("Synthetic").surname("Respondent")
            .restrictionReason("SYNTHETIC_PRIVATE").build();
        return new ApplicantAccountAtAGlanceData(ApplicantCreditorEntity.builder().id(101L).versionNumber(7L)
            .accountNumber("A101").party(applicant).build(), 301L, 201L, "R201", respondent, creditor, bacs);
    }
}
