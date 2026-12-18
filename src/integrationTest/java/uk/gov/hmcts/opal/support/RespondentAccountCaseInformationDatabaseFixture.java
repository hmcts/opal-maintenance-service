package uk.gov.hmcts.opal.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.PlatformTransactionManager;

import javax.sql.DataSource;

/** Used only in disposable integration databases; reuses the existing guarded audit provider. */
public record RespondentAccountCaseInformationDatabaseFixture(DataSource dataSource, JdbcTemplate jdbc,
                                                              PlatformTransactionManager transactions) {
    public void reset() {
        // These polymorphic targets have no incoming FK; remove them before the base fixture resets its BU.
        jdbc.update("DELETE FROM public.major_creditors WHERE major_creditor_id BETWEEN 931201 AND 931205");
        new RespondentAccountPartyReplacementDatabaseFixture(dataSource, jdbc, transactions).reset();
        new ResourceDatabasePopulator(new ClassPathResource(
            "db/account-details/respondent-account-case-information-test-data.sql")).execute(dataSource);
    }
}
