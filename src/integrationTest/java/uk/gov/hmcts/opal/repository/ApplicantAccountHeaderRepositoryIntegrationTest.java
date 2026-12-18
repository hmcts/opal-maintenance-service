package uk.gov.hmcts.opal.repository;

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
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Consumer verification requires the separately delivered PO-11806 migration; no replacement view is installed. */
@AutoConfigureMockMvc
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=true"})
@Transactional
@Sql({"/draft-casefile/reference-fixtures.sql", "/applicant-account/header-fixtures.sql"})
class ApplicantAccountHeaderRepositoryIntegrationTest extends BaseIntegrationTest {
    @Autowired private ApplicantAccountHeaderRepository repository;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MockMvc mvc;
    @MockitoBean private LDClientInterface flags;

    @BeforeEach
    void requireDeliveredView() {
        assumeTrue(Boolean.TRUE.equals(jdbc.queryForObject(
            "SELECT to_regclass('public.v_applicant_accounts_header') IS NOT NULL", Boolean.class)),
            "PO-11806 view must be delivered; skipped cases are unverified consumer obligations");
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void realViewSurnameOnlyApplicantReturns200WithForenamesOmitted() throws Exception {
        jdbc.update("UPDATE parties SET forenames = NULL WHERE party_id = 9000000004");
        assertThat(repository.findByAccountId(9000000003L).getFirst().forenames()).isNull();
        when(flags.boolVariation(eq("release-1c-rm-account-details"), any(LDContext.class), eq(false)))
            .thenReturn(true);

        mvc.perform(get("/applicant-accounts/9000000003/header-summary").with(authentication(
            DraftCasefileHttpFixture.token((short) 2, MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))))
            .andExpect(status().isOk())
            .andExpect(header().string("ETag", "\"7\""))
            .andExpect(jsonPath("$.applicant_account_id").value("9000000003"))
            .andExpect(jsonPath("$.party_details.organisation").value(false))
            .andExpect(jsonPath("$.party_details.individual_details.surname").value("Applicant"))
            .andExpect(jsonPath("$.party_details.individual_details.forenames").doesNotHaveJsonPath());
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void realViewPreservesDistinctIdentitiesAndLinkedStatus() {
        var rows = repository.findByAccountId(9000000003L);
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.applicantAccountId()).isEqualTo(9000000003L);
        assertThat(row.applicantAccountPartyId()).isEqualTo(9000000002L);
        assertThat(row.partyId()).isEqualTo(9000000004L);
        assertThat(row.respondentAccountId()).isEqualTo(101L);
        assertThat(row.accountStatus()).isEqualTo("L");
        assertThat(row.versionNumber()).isEqualTo(7L);
        jdbc.update("UPDATE respondent_accounts SET account_status = 'C' WHERE respondent_account_id = 101");
        assertThat(repository.findByAccountId(9000000003L).getFirst().accountStatus()).isEqualTo("C");
    }

    @ParameterizedTest
    @ValueSource(strings = {"active", "expired", "completed"})
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void everyMatchingLifecycleQualifiesWithoutMultiplyingPayments(String lifecycle) {
        term(1L, 9000000003L, lifecycle);
        term(2L, 9000000003L, "completed");
        transaction(1L, 9000000003L, "2000-01-01", "10.25", false);
        transaction(2L, 9000000003L, "2026-12-01", "2.50", false);
        transaction(3L, 9000000003L, "2026-12-01", "99.00", true);
        transaction(4L, 9000000003L, "2026-12-01", "88.00", null);
        transaction(5L, 9000000007L, "2026-12-01", "77.00", false);
        var rows = repository.findByAccountId(9000000003L);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().isCreditor()).isTrue();
        assertThat(rows.getFirst().awaitingPayout()).isEqualByComparingTo("12.75");
        assertThat(rows.getFirst().paymentHold()).isTrue();
        jdbc.update("UPDATE creditor_accounts SET hold_payout = false WHERE creditor_account_id = 9000000003");
        assertThat(repository.findByAccountId(9000000003L).getFirst().paymentHold()).isFalse();
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void eligibleEmptySetIsZeroButWrongCreditorDoesNotQualify() {
        term(1L, 9000000007L, "active");
        var row = repository.findByAccountId(9000000003L).getFirst();
        assertThat(row.isCreditor()).isFalse();
        assertThat(row.awaitingPayout()).isNull();
        term(2L, 9000000003L, "active");
        assertThat(repository.findByAccountId(9000000003L).getFirst().awaitingPayout()).isEqualByComparingTo("0");
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void missingOrNonApplicantAssociationCannotReturnAnotherAccount() {
        jdbc.update("UPDATE respondent_account_parties SET association_type = 'Respondent'"
            + " WHERE respondent_account_party_id = 9000000002");
        assertThat(repository.findByAccountId(9000000003L)).isEmpty();
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void conflictingAssociationsRemainVisibleToTheService() {
        jdbc.update("INSERT INTO respondent_account_parties VALUES (9000000008, 102, 9000000003, 'Applicant')");
        assertThat(repository.findByAccountId(9000000003L)).hasSize(2);
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void matchingCreditorOnAnotherRespondentDoesNotQualify() {
        term(1L, 9000000003L, "active");
        jdbc.update("UPDATE order_terms SET respondent_account_id = 102 WHERE order_terms_id = 1");
        assertThat(repository.findByAccountId(9000000003L).getFirst().isCreditor()).isFalse();
    }

    @Test
    @JiraStory("PO-11778")
    @JiraEpic("PO-6507")
    void orphanedCreditorAssociationIsDistinguishedFromBrokenExistingAccount() {
        jdbc.update("UPDATE respondent_account_parties SET associated_account_id = 9000000099"
            + " WHERE respondent_account_party_id = 9000000002");
        var rows = repository.findByAccountId(9000000099L);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().accountExists()).isFalse();
        assertThat(rows.getFirst().applicantAccountId()).isNull();
    }

    private void term(long id, long creditor, String lifecycle) {
        jdbc.update("""
            INSERT INTO order_terms (order_terms_id, respondent_account_id, creditor_account_id, result_id,
                posted_date, imposed_date, imposed_amount, completed, expiry_date, expiry_terms)
            VALUES (?, 101, ?, 'MAT', TIMESTAMP '2025-01-01', TIMESTAMP '2025-01-01', 50, ?,
                CASE WHEN ? THEN TIMESTAMP '2025-02-01' ELSE NULL END, ?)
            """, id, creditor, lifecycle.equals("completed"), lifecycle.equals("expired"), lifecycle.equals("expired"));
    }

    private void transaction(long id, long creditor, String date, String amount, Boolean processed) {
        jdbc.update("""
            INSERT INTO creditor_transactions (creditor_transaction_id, creditor_account_id, posted_date,
                transaction_type, transaction_amount, payment_processed)
            VALUES (?, ?, CAST(? AS timestamp), 'BACS', CAST(? AS numeric), ?)
            """, id, creditor, date, amount, processed);
    }
}
