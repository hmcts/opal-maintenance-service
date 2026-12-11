package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MinorCreditorBankDetailsAccess;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.gov.hmcts.opal.support.DraftCasefileHttpFixture;
import uk.gov.hmcts.opal.support.MinorCreditorAccountDetailsDatabaseFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false",
    "management.health.redis.enabled=false",
    "spring.jpa.open-in-view=false"
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class MinorCreditorAccountDetailsRepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private MinorCreditorAccountDetailsRepository repository;
    @Autowired
    private MinorCreditorBankDetailsAccess bankAccess;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private EntityManagerFactory entityManagerFactory;
    @Autowired
    private PlatformTransactionManager transactions;
    @MockitoBean
    private LoggingService logging;
    private MinorCreditorAccountDetailsDatabaseFixture fixture;

    @BeforeEach
    void createOwnedGraph() {
        fixture = new MinorCreditorAccountDetailsDatabaseFixture(jdbc, transactions);
        fixture.create();
    }

    @AfterEach
    void removeOwnedGraph() {
        fixture.cleanup();
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void readsPartyAddressCountryAndStoredBankingInOneStatement() {
        var statistics = entityManagerFactory.unwrap(SessionFactory.class).getStatistics();
        boolean previous = statistics.isStatisticsEnabled();
        statistics.setStatisticsEnabled(true);
        statistics.clear();
        try {
            var row = repository.findDetails(956003L).orElseThrow();
            assertThat(row.getCreditorAccountId()).isEqualTo(956003L);
            assertThat(row.getBusinessUnitId()).isEqualTo((short) 31961);
            assertThat(row.getVersionNumber()).isEqualTo(7L);
            assertThat(row.getPartyId()).isEqualTo(956013L);
            assertThat(row.getForenames()).isEqualTo("Rachel");
            assertThat(row.getSurname()).isEqualTo("Collins");
            assertThat(row.getAddressLine1()).isEqualTo("24 rue des Lilas");
            assertThat(row.getCountryId()).isEqualTo(956902L);
            assertThat(row.getCountryName()).isEqualTo("France");
            assertThat(row.getNonUkBankDetail()).contains("Banque du Rhone");
            assertThat(statistics.getPrepareStatementCount()).isEqualTo(1);
        } finally {
            statistics.setStatisticsEnabled(previous);
        }
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void applicantAssociationsDoNotMultiplyOrDisqualifyTheMinorCreditor() {
        assertThat(repository.findDetails(956010L)).isPresent();
        jdbc.update("DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id=956202");
        assertThat(repository.findDetails(956010L)).isPresent();
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void retainsMissingPartyForAuthorisationAndSafeResponseValidation() {
        jdbc.update("UPDATE public.creditor_accounts SET minor_creditor_party_id=NULL "
            + "WHERE creditor_account_id=956001");
        var row = repository.findDetails(956001L).orElseThrow();
        assertThat(row.getBusinessUnitId()).isEqualTo((short) 31961);
        assertThat(row.getPartyId()).isNull();
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void excludesUnknownAndOtherCreditorTypes() {
        assertThat(repository.findDetails(956999L)).isEmpty();
        assertThat(repository.findDetails(956005L)).isEmpty();
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void unconfiguredBankPermissionStartsSuccessfullyAndWithholdsEvenLegacyBacsGrant() {
        SecurityContextHolder.getContext().setAuthentication(DraftCasefileHttpFixture.token((short) 31961,
            123L, "BUU-1", Set.of(new Permission(11L, "View Creditor BACS"))));
        try {
            assertThat(bankAccess.canView((short) 31961)).isFalse();
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    @JiraStory("PO-11791")
    @JiraEpic("PO-6507")
    void duplicateFixtureCreationRefusesExistingDataAndCannotCleanUpTheOriginalGraph() {
        var another = new MinorCreditorAccountDetailsDatabaseFixture(jdbc, transactions);
        assertThatThrownBy(another::create).hasStackTraceContaining("setup refused existing fixture identities");
        another.cleanup();
        assertThat(repository.findDetails(956001L)).isPresent();
    }
}
