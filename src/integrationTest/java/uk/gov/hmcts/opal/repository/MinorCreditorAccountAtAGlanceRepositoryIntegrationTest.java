package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.util.Objects;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false",
    "management.health.redis.enabled=false",
    "spring.jpa.open-in-view=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts = "/db/account-details/provisional-minor-creditor-summary.sql",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
@Sql(scripts = "/db/account-details/provisional-minor-creditor-summary-data.sql",
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED,
        separator = ScriptUtils.EOF_STATEMENT_SEPARATOR))
class MinorCreditorAccountAtAGlanceRepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MinorCreditorAccountAtAGlanceRepository repository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManagerFactory entityManagerFactory;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoBean
    private LoggingService logging;

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void retainsAnUnlinkedCreditor() {
        var rows = repository.findSummaries(951003L);

        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().getRespondentAccountId()).isNull();
        assertThat(rows.getFirst().getRespondentPartyId()).isNull();
        assertThat(rows.getFirst().getRespondentRestrictPersonalInformation()).isNull();
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void repeatedOrderTermsForTheSameRespondentCollapse() {
        assertThat(repository.findSummaries(951007L)).hasSize(1);
        assertThat(repository.findSummaries(951007L).getFirst().getRespondentAccountId()).isEqualTo(951101L);
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void distinctRespondentsRemainAmbiguousAndTheReadIsBounded() {
        assertThat(repository.findSummaries(951008L)).hasSize(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(DISTINCT respondent_account_id) "
            + "FROM public.order_terms WHERE creditor_account_id=951008", Integer.class)).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void readsTheActualRespondentFlag(boolean restricted) {
        jdbc.update("UPDATE public.parties SET restrict_personal_information=? WHERE party_id=951111", restricted);

        assertThat(repository.findSummaries(951001L).getFirst().getRespondentRestrictPersonalInformation())
            .isEqualTo(restricted);
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void readsStoredIdentityAddressCountryVersionAndOwnerInOneQuery() {
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean enabled = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            var row = repository.findSummaries(951002L).getFirst();

            assertThat(row.getCreditorAccountId()).isEqualTo(951002L);
            assertThat(row.getBusinessUnitId()).isEqualTo((short) 31114);
            assertThat(row.getVersionNumber()).isEqualTo(7L);
            assertThat(row.getPartyId()).isEqualTo(951012L);
            assertThat(row.getOrganisation()).isTrue();
            assertThat(row.getOrganisationName()).isEqualTo("Meridian Support Foundation");
            assertThat(row.getAddressLine1()).isEqualTo("24 rue des Lilas");
            assertThat(row.getCountryId()).isEqualTo(951902L);
            assertThat(row.getCountryName()).isEqualTo("France");
            assertThat(row.getRespondentPartyId()).isEqualTo(951111L);
            assertThat(row.getRespondentSurname()).isEqualTo("Hayes");
            assertThat(row.getRespondentAccountNumber()).isEqualTo("26000101A");
            assertThat(statistics.getPrepareStatementCount()).isEqualTo(1L);
        } finally {
            statistics.setStatisticsEnabled(enabled);
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"MJ", "CF"})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void excludesOtherCreditorTypesAndUnknownAccounts(String type) {
        jdbc.update("UPDATE public.creditor_accounts SET creditor_account_type=?::public.t_creditor_account_type_enum "
            + "WHERE creditor_account_id=951005", type);

        assertThat(repository.findSummaries(951005L)).isEmpty();
        assertThat(repository.findSummaries(951999L)).isEmpty();
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void fixtureResetRejectsAnUnownedIdWithoutReplacingIt() {
        jdbc.update("DELETE FROM account_details_contract_fixture.minor_creditor_summary_fixture_rows "
            + "WHERE object_name='creditor_accounts' AND record_id='951001'");
        jdbc.update("UPDATE public.creditor_accounts SET account_number='UNRELATED' WHERE creditor_account_id=951001");
        try {
            assertThatThrownBy(this::resetFixture).hasStackTraceContaining("unowned fixture ID");
            assertThat(jdbc.queryForObject("SELECT account_number FROM public.creditor_accounts "
                + "WHERE creditor_account_id=951001", String.class)).isEqualTo("UNRELATED");
        } finally {
            jdbc.update("INSERT INTO account_details_contract_fixture.minor_creditor_summary_fixture_rows "
                + "VALUES ('creditor_accounts','951001') ON CONFLICT DO NOTHING");
        }
    }

    @Test
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void repeatResetRestoresOnlyRegisteredData() {
        jdbc.update("UPDATE public.parties SET surname='Changed' WHERE party_id=951011");
        jdbc.update("INSERT INTO public.countries "
            + "(country_id,cjs_code,country_name,date_used_from,active) "
            + "VALUES (9007199254743993,32000,'UNRELATED',DATE '2026-01-01',TRUE)");
        try {
            resetFixture();

            assertThat(repository.findSummaries(951001L).getFirst().getSurname()).isEqualTo("Carter");
            assertThat(jdbc.queryForObject("SELECT country_name FROM public.countries "
                + "WHERE country_id=9007199254743993", String.class)).isEqualTo("UNRELATED");
        } finally {
            jdbc.update("DELETE FROM public.countries WHERE country_id=9007199254743993");
        }
    }


    @ParameterizedTest
    @ValueSource(strings = {"Respondent", "Applicant"})
    @JiraStory("PO-11789")
    @JiraEpic("PO-6507")
    void resetRejectsAnUnownedPolymorphicReferenceWithoutChangingEitherGraph(String associationType) {
        jdbc.update("""
            INSERT INTO public.maintenance_applications
                (application_id,application_code,application_title,application_group,active,date_used_from)
            VALUES (31116,'MCSAFE','Unrelated application','Example',TRUE,DATE '2026-01-01')
            """);
        jdbc.update("""
            INSERT INTO public.respondent_accounts
            SELECT (jsonb_populate_record(NULL::public.respondent_accounts, to_jsonb(a)
                || jsonb_build_object('respondent_account_id',952101,'application_id',31116,
                                      'account_number','UNRELATED'))).*
              FROM public.respondent_accounts a WHERE respondent_account_id=951103
            """);
        long targetId = associationType.equals("Respondent") ? 951111L : 951001L;
        jdbc.update("""
            INSERT INTO public.respondent_account_parties
                (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
            VALUES (952201,952101,?,?::public.t_association_type_enum)
            """, targetId, associationType);
        jdbc.update("UPDATE public.parties SET surname='Must survive' WHERE party_id=951111");
        jdbc.update("UPDATE public.creditor_accounts SET account_number='MUST-SURVIVE' "
            + "WHERE creditor_account_id=951001");
        var externalAccount = jdbc.queryForMap(
            "SELECT * FROM public.respondent_accounts WHERE respondent_account_id=952101");
        var externalLink = jdbc.queryForMap(
            "SELECT * FROM public.respondent_account_parties WHERE respondent_account_party_id=952201");
        try {
            assertThatThrownBy(this::resetFixture).hasStackTraceContaining("unowned fixture reference");
            assertThat(jdbc.queryForObject("SELECT surname FROM public.parties WHERE party_id=951111", String.class))
                .isEqualTo("Must survive");
            assertThat(jdbc.queryForObject("SELECT account_number FROM public.creditor_accounts "
                + "WHERE creditor_account_id=951001", String.class)).isEqualTo("MUST-SURVIVE");
            assertThat(jdbc.queryForMap("SELECT * FROM public.respondent_accounts WHERE respondent_account_id=952101"))
                .isEqualTo(externalAccount);
            assertThat(jdbc.queryForMap("SELECT * FROM public.respondent_account_parties "
                + "WHERE respondent_account_party_id=952201")).isEqualTo(externalLink);
        } finally {
            jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id=952201");
            jdbc.update("DELETE FROM public.respondent_accounts WHERE respondent_account_id=952101");
            jdbc.update("DELETE FROM public.maintenance_applications WHERE application_id=31116");
        }
    }

    private void resetFixture() {
        var script = new ResourceDatabasePopulator(
            new ClassPathResource("db/account-details/provisional-minor-creditor-summary-data.sql"));
        script.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        new TransactionTemplate(transactions).executeWithoutResult(status ->
            script.execute(Objects.requireNonNull(jdbc.getDataSource())));
    }
}
