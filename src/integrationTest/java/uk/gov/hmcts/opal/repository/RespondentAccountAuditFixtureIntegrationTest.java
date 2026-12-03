package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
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
class RespondentAccountAuditFixtureIntegrationTest extends BaseIntegrationTest {

    private static final String INITIALISE =
        "public.p_audit_initialise(bigint,public.t_associated_record_type_enum)";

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
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void installsOwnedProviderWithoutTouchingFlywayHistory() {
        final var before = jdbc.queryForList("SELECT * FROM public.flyway_schema_history ORDER BY installed_rank");
        final var catalogueId = jdbc.queryForObject(
            "SELECT 'public.amendment_fields'::regclass::oid::bigint", Long.class);
        jdbc.update("INSERT INTO public.amendment_fields VALUES (30000, 'Unrelated catalogue item')");
        fixture.installAuditProvider();
        assertThat(providerId()).isNotNull();
        assertThat(jdbc.queryForObject("SELECT 'public.amendment_fields'::regclass::oid::bigint", Long.class))
            .isEqualTo(catalogueId);
        assertThat(jdbc.queryForObject("SELECT data_item FROM public.amendment_fields WHERE field_code=30000",
            String.class)).isEqualTo("Unrelated catalogue item");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.amendment_fields WHERE field_code BETWEEN 1 AND 41",
            Integer.class)).isEqualTo(41);
        assertThat(jdbc.queryForList("SELECT * FROM public.flyway_schema_history ORDER BY installed_rank"))
            .isEqualTo(before);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void refusesUnownedPartialProvider() {
        jdbc.execute("CREATE TABLE public.amendments (amendment_id bigint PRIMARY KEY)");
        assertThatThrownBy(fixture::installAuditProvider).isInstanceOf(IllegalStateException.class);
        assertThat(providerId()).isNull();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM public.amendment_fields", Integer.class)).isZero();
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void preservesCompatibleExistingProvider() {
        fixture.installAuditProvider();
        var before = providerId();
        assertThat(before).isNotNull();
        fixture.installAuditProvider();
        assertThat(providerId()).isEqualTo(before);
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void refusesDirectInstallationOverAnUnknownProcedureSignature() {
        jdbc.execute("""
            ALTER TABLE public.parties ADD COLUMN main_telephone_number varchar(35),
                ADD COLUMN other_telephone_number varchar(35);
            CREATE PROCEDURE public.p_audit_initialise(IN value integer)
                LANGUAGE plpgsql AS $$ BEGIN NULL; END; $$;
            """);
        var script = new ResourceDatabasePopulator(
            new ClassPathResource("db/account-details/respondent_account_audit_fixture.sql"));
        script.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        assertThatThrownBy(() -> script.execute(dataSource)).hasStackTraceContaining("installation refused");
    }

    private Long providerId() {
        return jdbc.queryForObject("SELECT to_regprocedure(?)::oid::bigint", Long.class, INITIALISE);
    }
}
