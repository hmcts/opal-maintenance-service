package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.context.jdbc.SqlConfig;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.support.RespondentAccountPartyDatabaseFixture;
import uk.gov.hmcts.opal.support.RespondentAccountSqlCaptureConfiguration;
import uk.gov.hmcts.opal.support.RespondentAccountSqlCaptureConfiguration.StatementCapture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import javax.sql.DataSource;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import(RespondentAccountSqlCaptureConfiguration.class)
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false", "management.health.redis.enabled=false", "launchdarkly.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@Sql(scripts = "/db/account-details/provisional-respondent-party.sql",
    executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS,
    config = @SqlConfig(transactionMode = SqlConfig.TransactionMode.ISOLATED))
class RespondentAccountPartyRepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private RespondentAccountPartyRepository repository;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private DataSource dataSource;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private StatementCapture capture;

    @BeforeEach
    void prepareOwnedGraph() {
        new RespondentAccountPartyDatabaseFixture(dataSource, jdbc, transactions).reset();
        capture.clear();
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void findsOnlyRequestedRespondentAssociation() {
        jdbc.update("""
            INSERT INTO public.respondent_account_parties
                (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
            VALUES (920102,920001,920012,'Applicant'), (920103,920001,920013,'Central Authority')
            """);
        var rows = repository.findParty(920001L);
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.getRespondentAccountPartyId()).isEqualTo(920101L);
        assertThat(row.getExpectedPartyId()).isEqualTo(920011L);
        assertThat(row.getPartyId()).isEqualTo(920011L);
        assertThat(row.getForenames()).isEqualTo("Synthetic");
        assertThat(row.getAliasId()).isNull();
        assertThat(row.getMainTelephoneNumber()).isEqualTo("01632 960001");
        assertThat(row.getOtherTelephoneNumber()).isEqualTo("01632 960002");
        assertThat(row.getJoinedDebtorDetailId()).isEqualTo(920301L);
        assertThat(row.getJoinedThirdPartyContactId()).isEqualTo(920401L);
        assertThat(repository.findParty(929999L)).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing", "other-account", "Applicant", "Central Authority"})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void retainsAccountForMissingOrWrongAssociation(String scenario) {
        if (scenario.equals("missing")) {
            jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id=920101");
        } else if (scenario.equals("other-account")) {
            jdbc.update("UPDATE public.respondent_account_parties SET respondent_account_id=920002 WHERE "
                + "respondent_account_party_id=920101");
        } else if (!scenario.equals("missing")) {
            jdbc.update("UPDATE public.respondent_account_parties "
                + "SET association_type=CAST(? AS public.t_association_type_enum) WHERE "
                + "respondent_account_party_id=920101", scenario);
        }
        var row = repository.findParty(920001L).getFirst();
        assertThat(row.getRespondentAccountId()).isEqualTo(920001L);
        assertThat(row.getBusinessUnitId()).isEqualTo((short) 31002);
        assertThat(row.getRespondentAccountPartyId()).isNull();
        assertThat(row.getPartyId()).isNull();
        assertThat(row.getForenames()).isNull();
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void retainsDanglingTargetIdentity() {
        jdbc.update("UPDATE public.respondent_account_parties SET associated_account_id=929999 "
            + "WHERE respondent_account_party_id=920101");
        var row = repository.findParty(920001L).getFirst();
        assertThat(row.getExpectedPartyId()).isEqualTo(929999L);
        assertThat(row.getPartyId()).isNull();
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void boundsAndOrdersAliasRows() {
        addAliases(7);
        var rows = repository.findParty(920001L);
        assertThat(rows).hasSize(6);
        assertThat(rows).extracting(RespondentAccountPartyProjection::getAliasId)
            .containsExactly(920201L, 920202L, 920203L, 920204L, 920205L, 920206L);
        assertThat(rows).extracting(RespondentAccountPartyProjection::getAliasSequenceNumber).containsOnly(1);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void readsInactiveCountriesAndNativeWidths() {
        jdbc.update("UPDATE public.countries SET active=false WHERE country_id IN (920021,920022,920023)");
        var row = repository.findParty(920001L).getFirst();
        assertThat(row.getBusinessUnitId()).isInstanceOf(Short.class);
        assertThat(row.getVersionNumber()).isEqualTo(7L);
        assertThat(row.getDateOfBirth()).isEqualTo(LocalDate.parse("2000-03-01"));
        assertThat(row.getCountryName()).isEqualTo("Synthetic Country");
        assertThat(row.getEmployerCountryName()).isEqualTo("Synthetic Work Country");
        assertThat(row.getThirdPartyCountryName()).isEqualTo("Synthetic Contact Country");
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 5})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void usesOneAccountSelectForZeroOneAndFiveAliases(int count) {
        addAliases(count);
        capture.clear();
        assertThat(repository.findParty(920001L)).hasSize(Math.max(1, count));
        assertThat(capture.accountSelects()).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void overlayFailsOnSecondOrPartialApplicationWithoutHistoryChange(boolean partial) {
        var before = jdbc.queryForList("SELECT * FROM public.flyway_schema_history ORDER BY installed_rank");
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
            if (partial) {
                jdbc.execute("ALTER TABLE public.parties DROP COLUMN main_telephone_number");
            }
            new ResourceDatabasePopulator(new ClassPathResource("db/account-details/provisional-respondent-party.sql"))
                .execute(dataSource);
        })).isInstanceOf(RuntimeException.class);
        assertThat(jdbc.queryForList("SELECT * FROM public.flyway_schema_history ORDER BY installed_rank"))
            .isEqualTo(before);
        assertThat(jdbc.queryForList("""
            SELECT column_name, data_type, character_maximum_length, is_nullable FROM information_schema.columns
             WHERE table_schema='public' AND table_name='parties'
               AND column_name IN ('main_telephone_number','other_telephone_number') ORDER BY column_name
            """)).hasSize(2).allSatisfy(column -> {
                assertThat(column.get("data_type")).isEqualTo("character varying");
                assertThat(column.get("character_maximum_length")).isEqualTo(35);
                assertThat(column.get("is_nullable")).isEqualTo("YES");
            });
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='parties'
             AND column_name IN ('telephone_home','telephone_business','telephone_mobile')
            """, Integer.class)).isEqualTo(3);
    }

    @Test
    @JiraStory("PO-11784")
    @JiraEpic("PO-6507")
    void resetPreservesUnrelatedRowsAndCanRepeat() {
        jdbc.update("""
            INSERT INTO public.countries (country_id,cjs_code,country_name,date_used_from,active)
            VALUES (929998,31998,'Synthetic sibling',DATE '2026-01-01',true)
            """);
        try {
            prepareOwnedGraph();
            prepareOwnedGraph();
            assertThat(jdbc.queryForObject("SELECT country_name FROM public.countries WHERE country_id=929998",
                String.class)).isEqualTo("Synthetic sibling");
        } finally {
            jdbc.update("DELETE FROM public.countries WHERE country_id=929998");
        }
    }

    private void addAliases(int count) {
        for (int i = count - 1; i >= 0; i--) {
            jdbc.update("""
                INSERT INTO public.aliases (alias_id,party_id,sequence_number,forenames,surname)
                VALUES (?,920011,1,'Synthetic','Alias')
                """, 920201L + i);
        }
    }
}
