package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false", "management.health.redis.enabled=false", "launchdarkly.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts = {"/db/account-details/provisional-respondent-summary.sql",
    "/db/account-details/provisional-respondent-header.sql", "/db/account-details/provisional-respondent-party.sql"},
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
class RespondentAccountPartyManualFixtureIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager transactions;

    @BeforeEach
    void prepareUnextendedHeaderSample() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            jdbc.update("DELETE FROM public.aliases WHERE alias_id=920201");
            jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id=900101");
            jdbc.update("DELETE FROM public.respondent_accounts WHERE respondent_account_id=900001");
            jdbc.update("DELETE FROM public.parties WHERE party_id=900011");
            jdbc.update("DELETE FROM public.debtor_detail WHERE debtor_detail_id=920301");
            jdbc.update("DELETE FROM public.third_party_contact WHERE third_party_contact_id=920401");
            jdbc.update("DELETE FROM public.countries WHERE country_id IN (900021,920021,920022,920023)");
            jdbc.update("DELETE FROM public.business_units WHERE business_unit_id=31001");
            jdbc.update("DELETE FROM public.maintenance_applications WHERE application_id=31001");
            jdbc.update("DELETE FROM account_details_contract_fixture.respondent_header "
                + "WHERE respondent_account_id=900001");
            apply("provisional-respondent-header-data.sql");
        });
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void extendsOnlyTheExpectedHeaderSampleWithoutChangingFlyway() {
        final var history = jdbc.queryForList("SELECT * FROM public.flyway_schema_history ORDER BY installed_rank");
        extendHeaderSample();
        assertThat(jdbc.queryForMap("SELECT email_1,email_2,main_telephone_number,other_telephone_number "
            + "FROM public.parties WHERE party_id=900011")).containsExactlyInAnyOrderEntriesOf(Map.of(
                "email_1", "primary@example.com", "email_2", "secondary@example.com",
                "main_telephone_number", "01632 960001", "other_telephone_number", "01632 960002"));
        assertThat(jdbc.queryForMap("SELECT debtor_detail_id,third_party_contact_id "
            + "FROM public.respondent_accounts WHERE respondent_account_id=900001"))
            .containsExactlyInAnyOrderEntriesOf(Map.of("debtor_detail_id", 920301L, "third_party_contact_id", 920401L));
        assertThat(jdbc.queryForObject("SELECT party_id FROM public.aliases WHERE alias_id=920201", Long.class))
            .isEqualTo(900011L);
        assertThat(jdbc.queryForList("SELECT * FROM public.flyway_schema_history ORDER BY installed_rank"))
            .isEqualTo(history);
    }

    @ParameterizedTest
    @ValueSource(strings = {"email_1", "email_2", "main_telephone_number", "other_telephone_number"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void refusesToOverwriteAnyExistingContactValue(String column) {
        jdbc.update("UPDATE public.parties SET " + column + "='synthetic@example.com' WHERE party_id=900011");
        var before = graphSnapshot();
        assertThatThrownBy(this::extendHeaderSample).isInstanceOf(RuntimeException.class);
        assertThat(graphSnapshot()).isEqualTo(before);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void refusesAMissingPartyWithoutWritingChildren() {
        jdbc.update("DELETE FROM public.parties WHERE party_id=900011");
        var before = graphSnapshot();
        assertThatThrownBy(this::extendHeaderSample).isInstanceOf(RuntimeException.class);
        assertThat(graphSnapshot()).isEqualTo(before);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void refusesASecondApplicationWithoutChangingTheGraph() {
        extendHeaderSample();
        var before = graphSnapshot();
        assertThatThrownBy(this::extendHeaderSample).isInstanceOf(RuntimeException.class);
        assertThat(graphSnapshot()).isEqualTo(before);
    }

    private Map<String, List<String>> graphSnapshot() {
        Map<String, List<String>> snapshot = new LinkedHashMap<>();
        for (var table : List.of("public.parties", "public.respondent_accounts", "public.respondent_account_parties",
            "public.countries", "public.debtor_detail", "public.third_party_contact", "public.aliases",
            "public.flyway_schema_history", "account_details_contract_fixture.respondent_header")) {
            snapshot.put(table, jdbc.queryForList("SELECT to_jsonb(t)::text FROM " + table
                + " t ORDER BY to_jsonb(t)::text", String.class));
        }
        return snapshot;
    }

    private void extendHeaderSample() {
        new TransactionTemplate(transactions).executeWithoutResult(status ->
            apply("provisional-respondent-party-data.sql"));
    }

    private void apply(String filename) {
        var script = new ResourceDatabasePopulator(new ClassPathResource("db/account-details/" + filename));
        // Submit the whole PostgreSQL script so the DO block's internal semicolons stay intact.
        script.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        script.execute(dataSource);
    }
}
