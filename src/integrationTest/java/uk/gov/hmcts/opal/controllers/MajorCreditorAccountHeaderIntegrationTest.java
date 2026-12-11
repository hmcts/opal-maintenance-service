package uk.gov.hmcts.opal.controllers;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;
import uk.gov.hmcts.opal.repository.MajorCreditorAccountHeaderRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Exercises HTTP through real JPA against PostgreSQL; the separately owned view has a consumer fixture. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MajorCreditorAccountHeaderIntegrationTest extends BaseIntegrationTest {
    private static final long ACCOUNT_ID = 6200000001L;
    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private OpenApiSchemaValidator schemas;
    @MockitoSpyBean
    private MajorCreditorAccountHeaderRepository repository;

    @BeforeEach
    void setup() {
        jdbc.execute("""
            CREATE TABLE public.major_creditor_header_fixture (creditor_account_id bigint, awaiting_payout numeric);
            CREATE VIEW public.v_major_creditor_account_header AS
                SELECT creditor_account_id, awaiting_payout FROM public.major_creditor_header_fixture;
            INSERT INTO public.business_units
                (business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language)
                VALUES (31101, 'ZH01', 'Synthetic header unit', 'Area', false);
            INSERT INTO public.major_creditors
                (major_creditor_id, business_unit_id, major_creditor_code, name, address_line_1,
                 active, central_authority)
                VALUES (6100000001, 31101, 'ZH01', 'Synthetic creditor', 'Synthetic address', true, false);
            INSERT INTO public.creditor_accounts
                (creditor_account_id, business_unit_id, account_number, creditor_account_type,
                 major_creditor_id, from_suspense, hold_payout, pay_by_bacs, version_number)
                VALUES (6200000001, 31101, 'SYNTHETIC101', 'MJ', 6100000001, false, true, false, 7);
            INSERT INTO public.major_creditor_header_fixture VALUES (6200000001, -12.75);
            """);
    }

    @AfterEach
    void cleanup() {
        jdbc.execute("""
            DROP VIEW IF EXISTS public.v_major_creditor_account_header;
            DROP TABLE IF EXISTS public.major_creditor_header_fixture;
            DELETE FROM public.creditor_accounts WHERE creditor_account_id = 6200000001;
            DELETE FROM public.major_creditors WHERE major_creditor_id = 6100000001;
            DELETE FROM public.business_units WHERE business_unit_id = 31101;
            """);
    }

    @Test
    @JiraStory("PO-11781")
    @JiraEpic("PO-6507")
    void returnsAllNineFieldsAndQuotedGoverningVersionFromDatabase() throws Exception {
        var result = mvc.perform(request(Long.toString(ACCOUNT_ID), 6L)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.length()").value(9))
            .andExpect(jsonPath("$.creditor_account_id").value("6200000001"))
            .andExpect(jsonPath("$.major_creditor_id").value(6100000001L))
            .andExpect(jsonPath("$.major_creditor_name").value("Synthetic creditor"))
            .andExpect(jsonPath("$.account_number").value("SYNTHETIC101"))
            .andExpect(jsonPath("$.account_type").value("Major creditor"))
            .andExpect(jsonPath("$.business_unit_id").value(31101))
            .andExpect(jsonPath("$.version").value(7))
            .andExpect(jsonPath("$.awaiting_payout").value(-12.75))
            .andExpect(jsonPath("$.payment_hold").value(true)).andReturn();
        schemas.validate("MajorCreditorAccountHeaderSummaryResponse", result.getResponse().getContentAsByteArray());
    }

    @Test
    @JiraStory("PO-11781")
    @JiraEpic("PO-6507")
    void centralAuthorityRemainsEligibleAndStoredFalseHoldAndZeroArePreserved() throws Exception {
        jdbc.update("UPDATE major_creditors SET central_authority = true WHERE major_creditor_id = 6100000001");
        jdbc.update("UPDATE creditor_accounts SET hold_payout = false, version_number = 0 "
            + "WHERE creditor_account_id = ?",
            ACCOUNT_ID);
        jdbc.update("UPDATE major_creditor_header_fixture SET awaiting_payout = 0");
        mvc.perform(request(Long.toString(ACCOUNT_ID), 6L)).andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"0\""))
            .andExpect(jsonPath("$.awaiting_payout").value(0))
            .andExpect(jsonPath("$.payment_hold").value(false));
    }

    @Test
    @JiraStory("PO-11781")
    @JiraEpic("PO-6507")
    void missingAndNonMajorAccountsUseSameExactShared404() throws Exception {
        assertNotFound("6200000999");
        for (String type : List.of("MN", "CF")) {
            jdbc.update("UPDATE creditor_accounts SET creditor_account_type = ?::t_creditor_account_type_enum "
                + "WHERE creditor_account_id = ?", type, ACCOUNT_ID);
            assertNotFound(Long.toString(ACCOUNT_ID));
        }
    }

    @Test
    @JiraStory("PO-11781")
    @JiraEpic("PO-6507")
    void permissionAndAuthenticationFailuresNeverAccessRepository() throws Exception {
        mvc.perform(request(Long.toString(ACCOUNT_ID), 11L)).andExpect(status().isForbidden());
        mvc.perform(get("/major-creditor-accounts/" + ACCOUNT_ID + "/header-summary"))
            .andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11781")
    @JiraEpic("PO-6507")
    void invalidIdentifiersReturn400BeforeRepository() throws Exception {
        for (String id : List.of("0", "-1", "invalid", "9223372036854775808")) {
            mvc.perform(request(id, 6L)).andExpect(status().isBadRequest())
                .andExpect(header().doesNotExist("ETag"));
        }
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11781")
    @JiraEpic("PO-6507")
    void readsWithinReadOnlyTransaction() throws Exception {
        doAnswer(invocation -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            assertThat(TransactionSynchronizationManager.isCurrentTransactionReadOnly()).isTrue();
            return invocation.callRealMethod();
        }).when(repository).findHeaders(ACCOUNT_ID);
        mvc.perform(request(Long.toString(ACCOUNT_ID), 6L)).andExpect(status().isOk());
    }

    @Test
    @JiraStory("PO-11781")
    @JiraEpic("PO-6507")
    void conflictingOrInvalidStoredRepresentationReturnsSafe500WithoutEtag() throws Exception {
        jdbc.update("INSERT INTO major_creditor_header_fixture VALUES (?, 1)", ACCOUNT_ID);
        mvc.perform(request(Long.toString(ACCOUNT_ID), 6L)).andExpect(status().isInternalServerError())
            .andExpect(header().doesNotExist("ETag"));
        jdbc.update("DELETE FROM major_creditor_header_fixture WHERE awaiting_payout = 1");
        jdbc.update("UPDATE creditor_accounts SET version_number = NULL WHERE creditor_account_id = ?", ACCOUNT_ID);
        mvc.perform(request(Long.toString(ACCOUNT_ID), 6L)).andExpect(status().isInternalServerError())
            .andExpect(header().doesNotExist("ETag"));
    }

    @Test
    @JiraStory("PO-11781")
    @JiraEpic("PO-6507")
    void databaseUnavailableReturnsShared503WithoutStoredDiagnostics() throws Exception {
        doThrow(new DataAccessResourceFailureException("SYNTHETIC_PRIVATE")).when(repository).findHeaders(ACCOUNT_ID);
        var result = mvc.perform(request(Long.toString(ACCOUNT_ID), 6L)).andExpect(status().isServiceUnavailable())
            .andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/database-unavailable"))
            .andReturn();
        assertThat(result.getResponse().getContentAsString()).doesNotContain("SYNTHETIC_PRIVATE");
    }

    private void assertNotFound(String id) throws Exception {
        mvc.perform(request(id, 6L)).andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith("application/problem+json"))
            .andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.type").value("https://hmcts.gov.uk/problems/entity-not-found"))
            .andExpect(jsonPath("$.title").value("Entity Not Found"))
            .andExpect(jsonPath("$.status").value(404))
            .andExpect(jsonPath("$.detail").value("The requested entity could not be found"))
            .andExpect(jsonPath("$.reason").value("Major creditor account not found"))
            .andExpect(jsonPath("$.retriable").value(false))
            .andExpect(jsonPath("$.operation_id").isNotEmpty());
    }

    private static MockHttpServletRequestBuilder request(String id, Long permission) {
        var state = UserStateV2.builder().userId(123L).name("Synthetic User")
            .domains(Map.of(Domain.MAINTENANCE, new DomainBusinessUnitUsers(List.of(
                new BusinessUnitUser("SYNTHETIC", (short) 1,
                    Set.of(new Permission(permission, "Synthetic permission")))))))
            .build();
        var jwt = Jwt.withTokenValue("synthetic-test-token").header("alg", "none")
            .claim("sub", "synthetic-user").build();
        return get("/major-creditor-accounts/" + id + "/header-summary").with(authentication(
            new OpalJwtAuthenticationToken(state, Domain.MAINTENANCE, jwt, List.of(), null)));
    }
}
