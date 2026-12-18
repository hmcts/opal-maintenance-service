package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateDatabaseFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false", "management.health.redis.enabled=false", "launchdarkly.enabled=false",
    "spring.jpa.open-in-view=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class CreditorAccountRepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private CreditorAccountRepository accounts;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    private MinorCreditorAccountUpdateDatabaseFixture fixture;

    @BeforeEach
    void prepare() {
        fixture = new MinorCreditorAccountUpdateDatabaseFixture(jdbc, transactions);
        fixture.reset();
    }

    @AfterEach
    void cleanup() {
        fixture.cleanup();
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void fetchesTheManagedMinorCreditorAndItsExistingParty() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var account = accounts.findMinorCreditorById(957001L).orElseThrow();
            assertThat(account.getBusinessUnitId()).isEqualTo((short) 31971);
            assertThat(account.getVersionNumber()).isEqualTo(7L);
            assertThat(account.getMinorCreditorParty().getPartyId()).isEqualTo(957101L);
            assertThat(account.getMinorCreditorParty().getForenames()).isEqualTo("Sarah Louise");
            assertThat(account.getBankSortCode()).isEqualTo("112233");
            assertThat(accounts.findMinorCreditorById(957002L).orElseThrow().getMinorCreditorParty()
                .getOrganisationName()).isEqualTo("Willow Support Trust");
            assertThat(accounts.findMinorCreditorById(957009L).orElseThrow().getMinorCreditorParty()
                .getOrganisation()).isNull();
        });
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void recognisesApplicantRoleByCreditorIdentityRatherThanPartyIdentity() {
        assertThat(accounts.hasApplicantAssociation(957004L)).isTrue();
        assertThat(accounts.hasApplicantAssociation(957005L)).isTrue();
        assertThat(accounts.hasApplicantAssociation(957104L)).isFalse();
        assertThat(accounts.hasApplicantAssociation(957001L)).isFalse();
        assertThat(accounts.findMinorCreditorById(957007L)).isEmpty();
        assertThat(accounts.findMinorCreditorById(957008L)).isEmpty();
        assertThat(accounts.findMinorCreditorById(957099L)).isEmpty();
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void advancesTheRootOnceAndRefreshesItsManagedVersion() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var account = accounts.findMinorCreditorById(957001L).orElseThrow();
            assertThat(accounts.advanceVersionIfCurrent(957001L, 7L)).isEqualTo(8L);
            assertThat(account.getVersionNumber()).isEqualTo(8L);
            assertThat(account.getLastChangedDate()).isEqualTo(LocalDateTime.of(2026, 12, 1, 10, 0));
        });
        assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status ->
            accounts.advanceVersionIfCurrent(957001L, 7L)))
            .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(accounts.findVersionNumber(957001L)).contains(8L);
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void persistsBankJsonAsAnObjectAndPreservesOtherFormData() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            var account = accounts.findMinorCreditorById(957004L).orElseThrow();
            account.getMinorCreditorParty().setSurname("Harrison");
            account.setNonUkBankDetail("{\"account_name\":\"Alice Turner\",\"payment_reference\":\"SUPPORT\"}");
            accounts.flush();
            accounts.advanceVersionIfCurrent(957004L, 7L);
        });
        assertThat(jdbc.queryForObject("SELECT json_typeof(non_uk_bank_detail) FROM public.creditor_accounts "
            + "WHERE creditor_account_id=957004", String.class)).isEqualTo("object");
        assertThat(jdbc.queryForObject("SELECT email_1 FROM public.parties WHERE party_id=957104", String.class))
            .isEqualTo("synthetic@example.invalid");
        assertThat(jdbc.queryForObject("SELECT foreign_authority_reference FROM public.parties WHERE party_id=957104",
            String.class)).isEqualTo("SYNTHETIC_RETAINED_AUTHORITY");
        assertThat(jdbc.queryForObject("SELECT forenames FROM public.aliases WHERE alias_id=957431", String.class))
            .isEqualTo("Alice");
    }

    @Test
    @JiraStory("PO-11792")
    @JiraEpic("PO-6507")
    void preservesIdentifiersAndVersionsAboveJavascriptPrecision() {
        var account = accounts.findMinorCreditorById(9007199254751993L).orElseThrow();
        assertThat(account.getCreditorAccountId()).isEqualTo(9007199254751993L);
        assertThat(account.getMinorCreditorParty().getPartyId()).isEqualTo(9007199254751995L);
        assertThat(account.getVersionNumber()).isEqualTo(9007199254751997L);
    }
}
