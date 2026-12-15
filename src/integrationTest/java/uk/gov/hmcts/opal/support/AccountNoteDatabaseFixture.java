package uk.gov.hmcts.opal.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Owns only PO-11796 rows in disposable integration databases; no views or audit providers. */
public final class AccountNoteDatabaseFixture {

    public static final short OWNING_BU = 31981;
    public static final short OTHER_BU = 31982;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transactions;
    private boolean created;

    public AccountNoteDatabaseFixture(JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    public void prepare() {
        cleanup();
        transactions.executeWithoutResult(status -> {
            var script = new ResourceDatabasePopulator(
                new ClassPathResource("db/account-details/account-note-data.sql"));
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
            jdbc.update("""
                DELETE FROM public.notes WHERE associated_record_type IN ('respondent_accounts','creditor_accounts')
                AND associated_record_id IN ('958001','958002','958101','958102','958103','958104','958105',
                                             '9007199254760001','9007199254760003')
                """);
            jdbc.update("DELETE FROM public.respondent_account_parties "
                + "WHERE respondent_account_party_id BETWEEN 958401 AND 958403");
            jdbc.update("DELETE FROM public.creditor_accounts WHERE creditor_account_id BETWEEN 958101 AND 958105 "
                + "OR creditor_account_id=9007199254760003");
            jdbc.update("DELETE FROM public.respondent_accounts "
                + "WHERE respondent_account_id IN (958001,958002,9007199254760001)");
            jdbc.update("DELETE FROM public.maintenance_applications WHERE application_id=31981");
            jdbc.update("DELETE FROM public.business_units WHERE business_unit_id IN (31981,31982)");
        });
        created = false;
    }
}
