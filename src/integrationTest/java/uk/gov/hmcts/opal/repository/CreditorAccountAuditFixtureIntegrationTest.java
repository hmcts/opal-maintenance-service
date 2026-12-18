package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementDatabaseFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false", "management.health.redis.enabled=false", "launchdarkly.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Transactional
class CreditorAccountAuditFixtureIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;

    private RespondentAccountPartyReplacementDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new RespondentAccountPartyReplacementDatabaseFixture(dataSource, jdbc, transactions);
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void installsCreditorAuditWithoutReplacingMigratedCatalogueOrFlywayHistory() {
        final var history = jdbc.queryForList("SELECT * FROM public.flyway_schema_history ORDER BY installed_rank");
        final var catalogue = jdbc.queryForObject("SELECT 'public.amendment_fields'::regclass::oid::bigint",
            Long.class);
        jdbc.update("INSERT INTO public.amendment_fields VALUES (30000, 'Unrelated catalogue item')");

        fixture.installAuditProvider();

        assertThat(jdbc.queryForObject("SELECT to_regclass('public.v_audit_creditor_accounts')::text", String.class))
            .isNotNull();
        assertThat(jdbc.queryForObject("SELECT provider_version FROM account_details_contract_fixture.audit_provider "
            + "WHERE provider_key='PO-11786-respondent-audit'", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT 'public.amendment_fields'::regclass::oid::bigint", Long.class))
            .isEqualTo(catalogue);
        assertThat(jdbc.queryForObject("SELECT data_item FROM public.amendment_fields WHERE field_code=30000",
            String.class)).isEqualTo("Unrelated catalogue item");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.amendment_fields "
            + "WHERE field_code BETWEEN 42 AND 53", Integer.class)).isEqualTo(12);
        assertThat(jdbc.queryForList("SELECT * FROM public.flyway_schema_history ORDER BY installed_rank"))
            .isEqualTo(history);
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void upgradesOnlyTheRecognisedOldFixtureWithoutLosingAmendmentHistory() {
        fixture.installAuditProvider();
        jdbc.execute("""
            INSERT INTO public.business_units
                (business_unit_id,business_unit_code,business_unit_name,business_unit_type,opal_domain,welsh_language)
            VALUES (31971,'P792','Worcester test unit','Accounting Division','MAINTENANCE',false);
            INSERT INTO public.amendments
                (business_unit_id,associated_record_type,associated_record_id,amended_date,amended_by,field_code,
                 old_value,new_value,function_code)
            VALUES (31971,'respondent_accounts','957901',TIMESTAMP '2026-12-01 10:00:00','caseworker-792',1,
                    'Previous synthetic name','Saved synthetic name','ACCOUNT_DETAILS');
            UPDATE account_details_contract_fixture.audit_provider SET provider_version=2
            WHERE provider_key='PO-11786-respondent-audit';
            DROP VIEW public.v_audit_creditor_accounts;
            """);
        final var amendments = jdbc.queryForList("SELECT * FROM public.amendments ORDER BY amendment_id");
        var before = routineIds();

        fixture.installAuditProvider();

        assertThat(jdbc.queryForObject("SELECT provider_version FROM account_details_contract_fixture.audit_provider "
            + "WHERE provider_key='PO-11786-respondent-audit'", Integer.class)).isEqualTo(3);
        assertThat(routineIds()).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT * FROM public.amendments ORDER BY amendment_id")).isEqualTo(amendments);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void refusesCreditorObjectsNotOwnedByTheRecognisedOlderProvider(boolean directSql) {
        fixture.installAuditProvider();
        jdbc.update("UPDATE account_details_contract_fixture.audit_provider SET provider_version=2");
        final var before = jdbc.queryForObject("SELECT pg_get_viewdef('public.v_audit_creditor_accounts'::regclass)",
            String.class);
        if (directSql) {
            jdbc.execute((ConnectionCallback<Void>) connection -> {
                var savepoint = connection.setSavepoint();
                var script = new ResourceDatabasePopulator(
                    new ClassPathResource("respondent_account_audit_fixture.sql"));
                script.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
                assertThatThrownBy(() -> script.populate(connection)).isInstanceOf(RuntimeException.class);
                connection.rollback(savepoint);
                connection.releaseSavepoint(savepoint);
                return null;
            });
        } else {
            assertThatThrownBy(fixture::installAuditProvider).isInstanceOf(IllegalStateException.class);
        }
        assertThat(jdbc.queryForObject("SELECT pg_get_viewdef('public.v_audit_creditor_accounts'::regclass)",
            String.class))
            .isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT provider_version FROM account_details_contract_fixture.audit_provider",
            Integer.class)).isEqualTo(2);
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void repeatsInstallationWithoutReplacingTheProvider() {
        fixture.installAuditProvider();
        var before = routineIds();
        fixture.installAuditProvider();
        assertThat(routineIds()).isEqualTo(before);
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void refusesAnUnownedPartialCreditorProvider() {
        jdbc.execute("CREATE VIEW public.v_audit_creditor_accounts AS SELECT 957001::bigint AS creditor_account_id");
        assertThatThrownBy(fixture::installAuditProvider).isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.amendment_fields", Integer.class)).isZero();
    }

    private Object routineIds() {
        return jdbc.queryForList("""
            SELECT p.oid::bigint AS routine_id,p.proname FROM pg_proc p
            JOIN pg_namespace n ON n.oid=p.pronamespace WHERE n.nspname='public'
            AND p.proname IN ('p_audit_initialise','p_audit_finalise') ORDER BY p.proname
            """);
    }
}
