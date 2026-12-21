package uk.gov.hmcts.opal.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Owns one atomically created graph in the disposable integration database, without resetting pre-existing rows. */
public final class MinorCreditorAccountDetailsDatabaseFixture {

    public static final short OWNING_BU = 31961;
    public static final short OTHER_BU = 31962;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private boolean created;

    public MinorCreditorAccountDetailsDatabaseFixture(JdbcTemplate jdbc, PlatformTransactionManager transactions) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactions);
    }

    public void create() {
        transactions.executeWithoutResult(status -> {
            var populator = new ResourceDatabasePopulator(
                new ClassPathResource("db/account-details/minor-creditor-details-data.sql"));
            populator.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
            populator.execute(jdbc.getDataSource());
        });
        created = true;
    }

    public void cleanup() {
        if (!created) {
            return;
        }
        transactions.executeWithoutResult(status -> {
            // Polymorphic targets have no FK: an unrelated reference must refuse cleanup, not be silently orphaned.
            var externalReferences = jdbc.queryForObject("""
                SELECT count(*) FROM public.respondent_account_parties
                 WHERE respondent_account_party_id NOT IN (956201,956202)
                   AND ((association_type='Applicant'
                         AND (associated_account_id BETWEEN 956001 AND 956010
                              OR associated_account_id=9007199254750993))
                     OR (association_type='Respondent'
                         AND (associated_account_id BETWEEN 956011 AND 956020
                              OR associated_account_id IN (956111,9007199254750995))))
                """, Long.class);
            if (externalReferences != null && externalReferences > 0) {
                throw new IllegalStateException("PO-11791 cleanup refused an external fixture reference");
            }
            jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id "
                + "IN (956201,956202)");
            jdbc.update("DELETE FROM public.respondent_accounts WHERE respondent_account_id=956101");
            jdbc.update("DELETE FROM public.creditor_accounts WHERE creditor_account_id BETWEEN 956001 AND 956010 "
                + "OR creditor_account_id=9007199254750993");
            jdbc.update("DELETE FROM public.parties WHERE party_id BETWEEN 956011 AND 956020 "
                + "OR party_id IN (956111,9007199254750995)");
            jdbc.update("DELETE FROM public.maintenance_applications WHERE application_id=31961");
            jdbc.update("DELETE FROM public.business_units WHERE business_unit_id IN (31961,31962)");
            jdbc.update("DELETE FROM public.countries WHERE country_id IN (956901,956902)");
        });
        created = false;
    }
}
