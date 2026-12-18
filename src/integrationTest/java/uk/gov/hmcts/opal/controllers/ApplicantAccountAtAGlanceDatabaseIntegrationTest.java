package uk.gov.hmcts.opal.controllers;

import com.launchdarkly.sdk.LDContext;
import com.launchdarkly.sdk.server.interfaces.LDClientInterface;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.repository.ApplicantAccountSummaryRepository;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Real JPA consumer tests require the separately delivered PO-11809 view, never a replacement test view. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true"})
@Transactional
@Sql({"/draft-casefile/reference-fixtures.sql", "/applicant-account/at-a-glance-fixtures.sql"})
class ApplicantAccountAtAGlanceDatabaseIntegrationTest extends BaseIntegrationTest {
    @Autowired private ApplicantAccountSummaryRepository repository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @MockitoBean private LDClientInterface flags;

    @BeforeEach
    void requireDeliveredView() {
        assumeTrue(Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT to_regclass('public.v_applicant_accounts_summary') IS NOT NULL", Boolean.class)),
            "PO-11809 / PR #438 migration foundation must be installed to verify the real summary adapter");
        when(flags.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), anyBoolean()))
            .thenReturn(true);
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void realViewPreservesIdentifiersDateAndCreditorEtag() throws Exception {
        var rows = repository.findByAccountId(9000000003L);
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.applicantAccountPartyId()).isEqualTo(9000000002L);
        assertThat(row.partyId()).isEqualTo(9000000004L);
        assertThat(row.respondentPartyId()).isEqualTo(9000000005L);
        assertThat(row.birthDate()).isEqualTo(LocalDate.of(2000, 1, 1));
        request().andExpect(status().isOk()).andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.respondent_account_number").value("R101"))
            .andExpect(jsonPath("$.is_creditor").value(false))
            .andExpect(jsonPath("$.payout_status").doesNotExist());
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void surnameOnlyApplicantReturns200WithForenamesOmitted() throws Exception {
        jdbc.update("UPDATE parties SET forenames = NULL WHERE party_id = 9000000004");
        assertThat(repository.findByAccountId(9000000003L).getFirst().forenames()).isNull();
        request().andExpect(status().isOk())
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.forenames")
                .doesNotHaveJsonPath())
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.surname")
                .value("Applicant"))
            .andExpect(jsonPath("$.respondent_individual_details.forenames").value("Synthetic"));
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void surnameOnlyRespondentReturns200WithForenamesOmitted() throws Exception {
        jdbc.update("UPDATE parties SET forenames = NULL WHERE party_id = 9000000005");
        assertThat(repository.findByAccountId(9000000003L).getFirst().respondentForenames()).isNull();
        request().andExpect(status().isOk())
            .andExpect(jsonPath("$.respondent_individual_details.forenames").doesNotHaveJsonPath())
            .andExpect(jsonPath("$.respondent_individual_details.surname").value("Respondent"))
            .andExpect(jsonPath("$.applicant_account_party.party_details.individual_details.forenames")
                .value("Synthetic"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"active", "expired", "completed"})
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void matchingOrderTermCountsRegardlessOfLifecycleAndStoredHold(String lifecycle) throws Exception {
        term(1L, 9000000003L, lifecycle.equals("completed"), lifecycle.equals("expired"));
        term(2L, 9000000003L, true, true);
        assertThat(repository.findByAccountId(9000000003L)).hasSize(1);
        request().andExpect(status().isOk()).andExpect(jsonPath("$.is_creditor").value(true))
            .andExpect(jsonPath("$.payout_status.payment_method").value("BACS payments"))
            .andExpect(jsonPath("$.payout_status.payment_hold").value(false));
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void unrelatedCreditorOrderTermDoesNotQualifyApplicant() throws Exception {
        term(1L, 9000000007L, false, false);
        request().andExpect(status().isOk()).andExpect(jsonPath("$.is_creditor").value(false))
            .andExpect(jsonPath("$.payout_status").doesNotExist());
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void missingAssociationIs404AndDoesNotReadAnotherAccount() throws Exception {
        jdbc.update("DELETE FROM respondent_account_parties WHERE association_type = 'Applicant'");
        request().andExpect(status().isNotFound());
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void absentRespondentPartyRemainsAnInvalidAssociationInsteadOfDisappearing() throws Exception {
        jdbc.update("DELETE FROM respondent_account_parties WHERE association_type = 'Respondent'");
        assertThat(repository.findByAccountId(9000000003L)).hasSize(1);
        request().andExpect(status().isInternalServerError());
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void duplicateRespondentAssociationsAreRejected() throws Exception {
        jdbc.update("INSERT INTO respondent_account_parties VALUES (9000000008, 101, 9000000006, 'Respondent')");
        assertThat(repository.findByAccountId(9000000003L)).hasSize(2);
        request().andExpect(status().isInternalServerError());
    }

    @Test
    @JiraStory("PO-11777")
    @JiraEpic("PO-6507")
    void secondApplicantAssociationCannotBeHiddenByMissingViewJoin() throws Exception {
        jdbc.update("""
            INSERT INTO respondent_accounts
                (respondent_account_id, business_unit_id, account_number, application_id, account_balance,
                 orders_balance, orders_amount, payment_period, total_arrears, account_status,
                 last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
                 credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement,
                 version_number)
            SELECT 102, business_unit_id, 'SYNTH-R2', application_id, account_balance, orders_balance, orders_amount,
                 payment_period, total_arrears, account_status, last_movement_date, date_arrears_last_updated,
                 allow_cheques, cheque_clearance_period, credit_trans_clearance_period, casefile_type,
                 interest_flag, indexation, payment_arrangement, version_number
              FROM respondent_accounts WHERE respondent_account_id = 101
            """);
        jdbc.update("INSERT INTO respondent_account_parties VALUES (9000000008, 102, 9000000003, 'Applicant')");
        assertThat(repository.findByAccountId(9000000003L)).hasSize(2);
        request().andExpect(status().isInternalServerError());
    }

    private void term(long id, long creditor, boolean completed, boolean expired) {
        jdbc.update("""
            INSERT INTO order_terms (order_terms_id, respondent_account_id, creditor_account_id, result_id,
                posted_date, imposed_date, imposed_amount, completed, expiry_date, expiry_terms)
            VALUES (?, 101, ?, 'MAT', TIMESTAMP '2025-01-01', TIMESTAMP '2025-01-01', 50, ?,
                CASE WHEN ? THEN TIMESTAMP '2025-02-01' ELSE NULL END, ?)
            """, id, creditor, completed, expired, expired);
    }

    private org.springframework.test.web.servlet.ResultActions request() throws Exception {
        return mvc.perform(get("/applicant-accounts/9000000003/at-a-glance").with(authentication(
            DraftCasefileHttpFixture.token((short) 2, MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))));
    }
}
