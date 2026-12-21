package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import static org.assertj.core.api.Assertions.assertThat;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "spring.jpa.hibernate.ddl-auto=validate", "opal.redis.enabled=false", "management.health.redis.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RespondentAccountPartySchemaValidationIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private JdbcTemplate jdbc;

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void validatesManagedEntitiesUsingProvisionalColumnsOutsideFlywayHistory() {
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM information_schema.columns WHERE table_schema='public' AND table_name='parties'
            AND column_name IN ('main_telephone_number','other_telephone_number')
            AND data_type='character varying' AND character_maximum_length=35 AND is_nullable='YES'
            """, Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("""
            SELECT count(*) FROM flyway_schema_history
            WHERE script ILIKE '%provisional%' OR script ILIKE '%telephone_fixture%'
            """, Integer.class)).isZero();
    }
}
