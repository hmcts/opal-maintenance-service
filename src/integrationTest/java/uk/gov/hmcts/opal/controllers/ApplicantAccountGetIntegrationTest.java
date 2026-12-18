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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true"})
@Transactional
@Sql("/draft-casefile/reference-fixtures.sql")
class ApplicantAccountGetIntegrationTest extends BaseIntegrationTest {

    private static final String FLAG = "release-1c-rm-account-details";
    private static final String PATH = "/applicant-accounts/9000000003";
    @Autowired private MockMvc mvc;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private OpenApiSchemaValidator schema;
    @MockitoBean private LDClientInterface launchDarkly;
    @MockitoSpyBean private ApplicantAccountRepository repository;

    @BeforeEach
    void setUp() {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), anyBoolean())).thenReturn(true);
        // Jenkins tests the PR head; merge builds also apply the target's telephone replacement migration.
        boolean replacementTelephoneColumns = Boolean.TRUE.equals(jdbc.queryForObject("""
            SELECT EXISTS (
                SELECT 1 FROM information_schema.columns
                WHERE table_schema = 'public' AND table_name = 'parties' AND column_name = 'main_telephone_number'
            )
            """, Boolean.class));
        jdbc.update("""
            INSERT INTO parties (
                party_id,
                organisation,
                surname,
                forenames,
                birth_date,
                address_line_1,
                country_id,
                restrict_personal_information,
                %s,
                %s
            ) VALUES (
                9000000004,
                false,
                'Applicant',
                'Synthetic',
                DATE '2000-01-01',
                'Synthetic address',
                5000000301,
                false,
                'SYNTHETIC_MAIN',
                'SYNTHETIC_OTHER'
            )
            """.formatted(
                replacementTelephoneColumns ? "main_telephone_number" : "telephone_home",
                replacementTelephoneColumns ? "other_telephone_number" : "telephone_mobile"));
        jdbc.update("""
            INSERT INTO creditor_accounts (
                creditor_account_id,
                business_unit_id,
                account_number,
                creditor_account_type,
                minor_creditor_party_id,
                from_suspense,
                hold_payout,
                pay_by_bacs,
                version_number,
                bank_account_name,
                bank_sort_code,
                bank_account_number,
                bank_account_reference
            ) VALUES (
                9000000003,
                1,
                'SYNTH-APP',
                'MN',
                9000000004,
                false,
                false,
                true,
                7,
                'Synthetic',
                '123456',
                '12345678',
                'SYNTH'
            )
            """);
        jdbc.update("""
            INSERT INTO respondent_account_parties (
                respondent_account_party_id,
                respondent_account_id,
                associated_account_id,
                association_type
            ) VALUES (
                9000000002,
                101,
                9000000003,
                'Applicant'
            )
            """);
        jdbc.update("""
            INSERT INTO aliases (
                alias_id,
                party_id,
                surname,
                forenames,
                sequence_number
            ) VALUES (
                9000000005,
                9000000004,
                'Alias',
                'Synthetic',
                2
            )
            """);
        clearInvocations(repository);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void returnsDistinctStringIdsAndCreditorEtagWithoutBanking() throws Exception {
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.respondent_account_id").value("101"))
            .andExpect(jsonPath("$.applicant_account_party.applicant_account_party_id").value("9000000002"))
            .andExpect(jsonPath("$.applicant_account_party.applicant_account_id").value("9000000003"))
            .andExpect(jsonPath("$.applicant_account_party.party_id").value("9000000004"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.party_id").value("9000000004"))
            .andExpect(jsonPath("$.applicant_account_party.contact_details.main_telephone_number")
                .value("SYNTHETIC_MAIN"))
            .andExpect(jsonPath("$.applicant_account_party.contact_details.other_telephone_number")
                .value("SYNTHETIC_OTHER"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.aliases[0].alias_id")
                .value("9000000005"))
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotHaveJsonPath())
            .andExpect(result -> schema.validate("ApplicantAccountGetResponse",
                result.getResponse().getContentAsByteArray()));
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void returnsSurnameOnlyApplicantWithNullForenamesOmitted() throws Exception {
        jdbc.update("UPDATE parties SET forenames = NULL WHERE party_id = 9000000004");
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.surname")
                .value("Applicant"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.forenames")
                .doesNotHaveJsonPath())
            .andExpect(result -> schema.validate("ApplicantAccountGetResponse",
                result.getResponse().getContentAsByteArray()));
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void permissionsInAnotherUnitPermitViewButWithholdBanking() throws Exception {
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 2,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS, MaintenancePermission.VIEW_CREDITOR_BACS))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type").doesNotHaveJsonPath());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void owningUnitPermissionReturnsUkBanking() throws Exception {
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS, MaintenancePermission.VIEW_CREDITOR_BACS))))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type.bank_account_type").value("UK Bank"))
            .andExpect(jsonPath("$.applicant_account_party.bank_account_type.non_uk_bank_details")
                .doesNotHaveJsonPath());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void missingApplicantAssociationReturnsApproved404() throws Exception {
        jdbc.update("UPDATE respondent_account_parties SET association_type = 'Respondent' "
            + "WHERE respondent_account_party_id = 9000000002");
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isNotFound()).andExpect(jsonPath("$.detail").value("Applicant account not found."))
            .andExpect(jsonPath("$.operation_id").isString());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void ambiguousApplicantAssociationReturnsSafe500() throws Exception {
        jdbc.update("""
            INSERT INTO respondent_accounts
                (respondent_account_id, business_unit_id, account_number, application_id, account_balance,
                 orders_balance, orders_amount, payment_period, total_arrears, account_status,
                 last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
                 credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement,
                 version_number)
            SELECT 102, business_unit_id, 'SYNTH-SECOND', application_id, account_balance,
                 orders_balance, orders_amount, payment_period, total_arrears, account_status,
                 last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
                 credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement,
                 version_number
            FROM respondent_accounts WHERE respondent_account_id = 101
            """);
        jdbc.update("""
            INSERT INTO respondent_account_parties (
                respondent_account_party_id,
                respondent_account_id,
                associated_account_id,
                association_type
            ) VALUES (
                9000000006,
                102,
                9000000003,
                'Applicant'
            )
            """);
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.detail").value("An unexpected error occurred while processing your request"))
            .andExpect(jsonPath("$.applicant_account_party").doesNotExist());
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void disabledFlagDoesNotReadAccount() throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), anyBoolean())).thenReturn(false);
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isNotFound());
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void unavailableFlagUsesFalseFallback() throws Exception {
        when(launchDarkly.boolVariation(eq(FLAG), any(LDContext.class), anyBoolean()))
            .thenAnswer(invocation -> invocation.getArgument(2));
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isNotFound());
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void deniedViewDoesNotReadAccount() throws Exception {
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1))))
            .andExpect(status().isForbidden());
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void unauthenticatedRequestIsRejected() throws Exception {
        mvc.perform(get(PATH)).andExpect(status().isUnauthorized());
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void incompleteVisibleBankingFailsWithoutLeakingAccountData() throws Exception {
        jdbc.update("UPDATE creditor_accounts SET bank_sort_code = NULL WHERE creditor_account_id = 9000000003");
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS, MaintenancePermission.VIEW_CREDITOR_BACS))))
            .andExpect(status().isInternalServerError())
            .andExpect(jsonPath("$.applicant_account_party").doesNotExist());
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "not-a-number"})
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void invalidPathIdentifierDoesNotReadAccount(String id) throws Exception {
        mvc.perform(get("/applicant-accounts/" + id).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isBadRequest());
        verifyNoInteractions(repository);
    }

    @Test
    @JiraStory("PO-11775")
    @JiraEpic("PO-6507")
    void databaseFailureReturns503() throws Exception {
        doThrow(new DataAccessResourceFailureException("Synthetic database failure"))
            .when(repository).findByAccountId(9000000003L);
        mvc.perform(get(PATH).with(authentication(DraftCasefileHttpFixture.token((short) 1,
            MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isServiceUnavailable());
    }
}
