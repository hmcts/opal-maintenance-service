package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false",
    "management.health.redis.enabled=false",
    "spring.jpa.open-in-view=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts = "/db/account-details/provisional-minor-creditor-header.sql",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Sql(scripts = {"/db/account-details/provisional-minor-creditor-header-bigint-cleanup.sql",
    "/db/account-details/provisional-minor-creditor-header-data.sql"},
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED,
        separator = ScriptUtils.EOF_STATEMENT_SEPARATOR))
class MinorCreditorAccountHeaderRepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MinorCreditorAccountHeaderRepository repository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManagerFactory entityManagerFactory;
    @MockitoBean
    private LoggingService logging;
    @Autowired
    private PlatformTransactionManager transactions;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void fixtureResetRejectsAnUnownedIdWithoutDeletingOrReplacingItsRow(boolean firstInstall) {
        jdbc.execute("""
            CREATE TABLE IF NOT EXISTS account_details_contract_fixture.minor_creditor_header_fixture_rows (
                object_name TEXT NOT NULL, record_id BIGINT NOT NULL, PRIMARY KEY (object_name, record_id))
            """);
        var ownership = jdbc.queryForList(
            "SELECT object_name, record_id FROM account_details_contract_fixture.minor_creditor_header_fixture_rows");
        jdbc.update("DELETE FROM account_details_contract_fixture.minor_creditor_header_fixture_rows "
            + (firstInstall ? "" : "WHERE object_name='creditor_accounts' AND record_id=940001"));
        jdbc.update("UPDATE public.creditor_accounts SET account_number='UNRELATED' WHERE creditor_account_id=940001");
        try {
            assertThatThrownBy(this::resetFixture).hasStackTraceContaining("unowned fixture ID");
            assertThat(jdbc.queryForObject("SELECT account_number FROM public.creditor_accounts "
                + "WHERE creditor_account_id=940001", String.class)).isEqualTo("UNRELATED");
            assertThat(header(940001L).getAwaitingPayout()).isEqualByComparingTo("125.35");
        } finally {
            ownership.forEach(row -> jdbc.update(
                "INSERT INTO account_details_contract_fixture.minor_creditor_header_fixture_rows "
                    + "VALUES (?,?) ON CONFLICT DO NOTHING", row.get("object_name"), row.get("record_id")));
        }
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void legitimateRepeatRestoresOnlyRegisteredFixtureRows() {
        jdbc.update("UPDATE account_details_contract_fixture.minor_creditor_payments "
            + "SET amount=200.10 WHERE payment_id=940701");

        resetFixture();

        assertThat(header(940001L).getAwaitingPayout()).isEqualByComparingTo("125.35");
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void ordinaryResetLeavesUnrelatedLargeIdsUntouched() {
        jdbc.update("""
            INSERT INTO public.business_units
                (business_unit_id, business_unit_code, business_unit_name,
                 business_unit_type, opal_domain, welsh_language)
            VALUES (31999, 'OTHR', 'Unrelated unit', 'Accounting Division', 'MAINTENANCE', FALSE)
            """);
        jdbc.update("""
            INSERT INTO public.creditor_accounts
                (creditor_account_id, business_unit_id, account_number, creditor_account_type,
                 from_suspense, hold_payout, pay_by_bacs)
            VALUES (9007199254742993, 31999, 'UNRELATED', 'CF', FALSE, FALSE, FALSE)
            """);

        resetFixture();

        assertThat(jdbc.queryForObject("SELECT account_number FROM public.creditor_accounts "
            + "WHERE creditor_account_id=9007199254742993", String.class)).isEqualTo("UNRELATED");
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void resetPreservesAnUnregisteredPaymentAndRollsBackItsOtherChanges() {
        jdbc.update("""
            INSERT INTO account_details_contract_fixture.minor_creditor_payments
                (payment_id, creditor_account_id, amount, payment_processed, transaction_date)
            VALUES (949799, 940001, 1.00, FALSE, DATE '2026-12-01')
            """);
        try {
            assertThatThrownBy(this::resetFixture).hasStackTraceContaining("foreign key constraint");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM "
                + "account_details_contract_fixture.minor_creditor_payments WHERE payment_id=949799", Integer.class))
                .isEqualTo(1);
            assertThat(header(940001L).getAwaitingPayout()).isEqualByComparingTo("126.35");
        } finally {
            jdbc.update("DELETE FROM account_details_contract_fixture.minor_creditor_payments WHERE payment_id=949799");
        }
    }

    private void resetFixture() {
        var script = new ResourceDatabasePopulator(
            new ClassPathResource("db/account-details/provisional-minor-creditor-header-data.sql"));
        script.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        new TransactionTemplate(transactions).executeWithoutResult(status ->
            script.execute(java.util.Objects.requireNonNull(jdbc.getDataSource())));
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void includesOnlyMatchingUnprocessedPaymentsAcrossAllDates() {
        assertThat(header(940001L).getAwaitingPayout()).isEqualByComparingTo("125.35");
        assertThat(header(940003L).getAwaitingPayout()).isEqualByComparingTo("43.21");
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void derivesTheTotalFromPaymentRowsAtReadTime() {
        jdbc.update("UPDATE account_details_contract_fixture.minor_creditor_payments "
            + "SET amount=200.10 WHERE payment_id=940701");

        assertThat(header(940001L).getAwaitingPayout()).isEqualByComparingTo("225.35");
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void retainsAnAccountWithoutQualifyingPayments() {
        assertThat(header(940004L).getAwaitingPayout()).isEqualByComparingTo("0.00");
        jdbc.update("UPDATE account_details_contract_fixture.minor_creditor_payments "
            + "SET payment_processed=TRUE WHERE creditor_account_id=940001");

        assertThat(header(940001L).getAwaitingPayout()).isEqualByComparingTo("0.00");
    }

    @ParameterizedTest
    @ValueSource(strings = {"MJ", "CF"})
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void excludesOtherCreditorTypes(String type) {
        jdbc.update("UPDATE public.creditor_accounts SET creditor_account_type=?::public.t_creditor_account_type_enum "
            + "WHERE creditor_account_id=940005", type);

        assertThat(repository.findHeaders(940005L)).isEmpty();
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void readsStoredAccountPartyAndBusinessUnitIdentity() {
        var row = header(940001L);

        assertThat(row.getCreditorAccountId()).isEqualTo(940001L);
        assertThat(row.getPartyId()).isEqualTo(940011L);
        assertThat(row.getVersionNumber()).isEqualTo(7L);
        assertThat(row.getBusinessUnitId()).isEqualTo((short) 31004);
        assertThat(row.getBusinessUnitCode()).isEqualTo("MC01");
        assertThat(row.getBusinessUnitName()).isEqualTo("Example Minor Creditor Unit");
        assertThat(row.getAccountNumber()).isEqualTo("26000001D");
        assertThat(row.getOrganisation()).isFalse();
        assertThat(row.getTitle()).isEqualTo("Ms");
        assertThat(row.getForenames()).isEqualTo("Sarah");
        assertThat(row.getSurname()).isEqualTo("Walker");
        assertThat(row.getPaymentHold()).isFalse();

        var organisation = header(940002L);
        assertThat(organisation.getPartyId()).isEqualTo(940012L);
        assertThat(organisation.getOrganisation()).isTrue();
        assertThat(organisation.getOrganisationName()).isEqualTo("Meridian Support Foundation");
        assertThat(organisation.getPaymentHold()).isTrue();
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void returnsNoHeaderForAnUnknownAccount() {
        assertThat(repository.findHeaders(949999L)).isEmpty();
    }

    @Test
    @JiraStory("PO-11788")
    @JiraEpic("PO-6507")
    void readsTheCompleteProjectionInOneStatement() {
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            var row = header(940001L);

            assertThat(row.getBusinessUnitName()).isEqualTo("Example Minor Creditor Unit");
            assertThat(row.getSurname()).isEqualTo("Walker");
            assertThat(row.getAwaitingPayout()).isEqualByComparingTo("125.35");
            assertThat(statistics.getPrepareStatementCount()).isEqualTo(1L);
        } finally {
            statistics.setStatisticsEnabled(enabled);
        }
    }

    private MinorCreditorAccountHeaderProjection header(Long accountId) {
        var rows = repository.findHeaders(accountId);
        assertThat(rows).hasSize(1);
        return rows.getFirst();
    }
}
