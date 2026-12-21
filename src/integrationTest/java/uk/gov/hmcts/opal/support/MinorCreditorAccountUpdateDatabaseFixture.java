package uk.gov.hmcts.opal.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Owns the synthetic update graph in disposable integration databases, including its amendment history. */
public final class MinorCreditorAccountUpdateDatabaseFixture {

    public static final short OWNING_BU = 31971;
    public static final short OTHER_BU = 31972;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private final PlatformTransactionManager transactionManager;
    private boolean created;

    public MinorCreditorAccountUpdateDatabaseFixture(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactionManager = transactionManager;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public void reset() {
        cleanup();
        new RespondentAccountPartyReplacementDatabaseFixture(jdbc.getDataSource(), jdbc, transactionManager)
            .installAuditProvider();
        transactions.executeWithoutResult(status -> {
            var script = new ResourceDatabasePopulator(
                new ClassPathResource("db/account-details/minor-creditor-update-data.sql"));
            script.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
            script.execute(jdbc.getDataSource());
        });
        created = true;
    }

    public void cleanup() {
        if (!created) {
            return;
        }
        transactions.executeWithoutResult(status -> {
            var externalReferences = jdbc.queryForObject("""
                SELECT count(*) FROM public.respondent_account_parties
                WHERE respondent_account_party_id NOT IN (957411,957412,957421,957422)
                  AND ((association_type='Applicant' AND (associated_account_id BETWEEN 957001 AND 957099
                       OR associated_account_id=9007199254751993))
                    OR (association_type='Respondent' AND (associated_account_id BETWEEN 957101 AND 957199
                       OR associated_account_id=9007199254751995)))
                """, Long.class);
            if (externalReferences != null && externalReferences > 0) {
                throw new IllegalStateException("PO-11792 cleanup refused an external fixture reference");
            }
            jdbc.update("""
                DELETE FROM public.amendments WHERE associated_record_type='creditor_accounts'
                AND (associated_record_id ~ '^9570[0-9][0-9]$' OR associated_record_id='9007199254751993')
                """);
            jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id "
                + "IN (957411,957412,957421,957422)");
            jdbc.update("DELETE FROM public.aliases WHERE alias_id=957431");
            jdbc.update("DELETE FROM public.respondent_accounts WHERE respondent_account_id IN (957301,957302)");
            jdbc.update("DELETE FROM public.creditor_accounts WHERE creditor_account_id BETWEEN 957001 AND 957099 "
                + "OR creditor_account_id=9007199254751993");
            jdbc.update("DELETE FROM public.parties WHERE party_id BETWEEN 957101 AND 957199 "
                + "OR party_id=9007199254751995");
            jdbc.update("DELETE FROM public.maintenance_applications WHERE application_id=31971");
            jdbc.update("DELETE FROM public.business_units WHERE business_unit_id IN (31971,31972)");
            jdbc.update("DELETE FROM public.countries WHERE country_id IN (957021,957022)");
        });
        created = false;
    }
}
