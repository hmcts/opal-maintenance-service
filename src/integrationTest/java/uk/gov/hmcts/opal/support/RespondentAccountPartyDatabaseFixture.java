package uk.gov.hmcts.opal.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;

public record RespondentAccountPartyDatabaseFixture(DataSource dataSource, JdbcTemplate jdbc,
                                                    PlatformTransactionManager transactions) {
    public void reset() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_id IN "
                + "(920001,920002,9007199254740993)");
            jdbc.update("DELETE FROM public.aliases WHERE party_id IN (920011,920012,9007199254740995)");
            jdbc.update("DELETE FROM public.respondent_accounts WHERE respondent_account_id IN "
                + "(920001,920002,9007199254740993)");
            jdbc.update("DELETE FROM public.parties WHERE party_id IN (920011,920012,9007199254740995)");
            jdbc.update("DELETE FROM public.debtor_detail WHERE debtor_detail_id IN (920301,920011)");
            jdbc.update("DELETE FROM public.third_party_contact WHERE third_party_contact_id IN (920401,920011)");
            jdbc.update("DELETE FROM public.maintenance_applications WHERE application_id=31002");
            jdbc.update("DELETE FROM public.business_units WHERE business_unit_id=31002");
            jdbc.update("DELETE FROM public.countries WHERE country_id IN (920021,920022,920023)");
            new ResourceDatabasePopulator(new ClassPathResource("db/account-details/respondent-party-test-data.sql"))
                .execute(dataSource);
        });
    }
}
