package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.entity.AliasEntity;
import uk.gov.hmcts.opal.entity.DebtorDetailEntity;
import uk.gov.hmcts.opal.entity.ThirdPartyContactEntity;
import uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementDatabaseFixture;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import javax.sql.DataSource;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false", "management.health.redis.enabled=false", "launchdarkly.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RespondentAccountPartyWriteRepositoryIntegrationTest extends BaseIntegrationTest {

    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private RespondentAccountWriteRepository accounts;
    @Autowired
    private PartyRepository parties;
    @Autowired
    private AliasRepository aliases;
    @Autowired
    private DebtorDetailRepository debtors;
    @Autowired
    private ThirdPartyContactRepository contacts;

    @BeforeEach
    void prepare() {
        new RespondentAccountPartyReplacementDatabaseFixture(dataSource, jdbc, transactions).reset();
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void updatesChildrenWithoutAdvancingTheRootVersion() {
        rollback(() -> {
            parties.findLockedByPartyId(930011L).orElseThrow().setSurname("Wilson");
            debtors.findLockedByDebtorDetailId(930301L).orElseThrow().setEmployerName("Oakfield Motors Ltd");
            contacts.findLockedByThirdPartyContactId(930401L).orElseThrow().setReference("HE/DT/2026/015");
            aliases.findLockedByPartyId(930011L).getFirst().setSurname("Turner");
            entityManager.flush();
            assertThat(jdbc.queryForObject("SELECT surname FROM parties WHERE party_id=930011", String.class))
                .isEqualTo("Wilson");
            assertThat(jdbc.queryForObject("SELECT employer_name FROM debtor_detail WHERE debtor_detail_id=930301",
                String.class)).isEqualTo("Oakfield Motors Ltd");
            assertThat(jdbc.queryForObject(
                "SELECT reference FROM third_party_contact WHERE third_party_contact_id=930401",
                String.class)).isEqualTo("HE/DT/2026/015");
            assertThat(jdbc.queryForObject("SELECT surname FROM aliases WHERE alias_id=930501", String.class))
                .isEqualTo("Turner");
            assertThat(accounts.findById(930001L).orElseThrow().getVersionNumber()).isEqualTo(7);
        });
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void allocatesChildIdsAndDeletesOnlySelectedAliases() {
        rollback(() -> {
            var alias = new AliasEntity();
            alias.setPartyId(930011L);
            alias.setSequenceNumber(2);
            alias.setForenames("Daniel");
            alias.setSurname("Wilson");
            aliases.saveAndFlush(alias);
            assertThat(alias.getAliasId()).isPositive().isNotEqualTo(930501);
            aliases.deleteById(930501L);
            aliases.flush();
            assertThat(aliases.findLockedByPartyId(930011L)).extracting(AliasEntity::getAliasId)
                .containsExactly(alias.getAliasId());
            final var debtor = debtors.saveAndFlush(new DebtorDetailEntity());
            var contact = new ThirdPartyContactEntity();
            contact.setNameOrganisation("Harriet Evans");
            contact.setRelationship("Solicitor");
            contact.setAddressLine1("18 Market Street");
            contact.setCountryId(930021L);
            contacts.saveAndFlush(contact);
            assertThat(debtor.getDebtorDetailId()).isPositive();
            assertThat(contact.getThirdPartyContactId()).isPositive();
        });
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void changesLinksBeforeAdvancingAndEvictingTheStaleImmutableRoot() {
        rollback(() -> {
            var root = accounts.findLockedById(930001L).orElseThrow();
            assertThat(root.getBusinessUnitId()).isEqualTo((short) 31003);
            assertThat(accounts.updateAssociatedDetails(930001L, null, null)).isEqualTo(1);
            assertThat(jdbc.queryForObject(
                "SELECT version_number FROM respondent_accounts WHERE respondent_account_id=930001",
                Long.class)).isEqualTo(7);
            assertThat(accounts.advanceVersion(root, 7)).isEqualTo(8);
            assertThat(entityManager.contains(root)).isFalse();
            var saved = accounts.findById(930001L).orElseThrow();
            assertThat(saved.getVersionNumber()).isEqualTo(8);
            assertThat(saved.getDebtorDetailId()).isNull();
            assertThat(saved.getThirdPartyContactId()).isNull();
        });
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void refusesUnlockedAndStaleRootVersionChanges() {
        rollback(() -> {
            var root = accounts.findById(930001L).orElseThrow();
            assertThatThrownBy(() -> accounts.advanceVersion(root, 7))
                .isInstanceOf(org.springframework.dao.InvalidDataAccessApiUsageException.class);
        });
        rollback(() -> {
            var root = accounts.findLockedById(930001L).orElseThrow();
            assertThatThrownBy(() -> accounts.advanceVersion(root, 6))
                .isInstanceOf(org.springframework.orm.ObjectOptimisticLockingFailureException.class);
        });
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void checksSharedRespondentChildrenWithoutCountingApplicantNumbers() {
        rollback(() -> {
            assertThat(accounts.hasOtherPartyReferences(930001L, 930011L)).isFalse();
            assertThat(accounts.hasOtherDebtorReferences(930001L, 930301L)).isFalse();
            assertThat(accounts.hasOtherThirdPartyReferences(930001L, 930401L)).isFalse();
            jdbc.update("""
                INSERT INTO respondent_account_parties
                    (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
                VALUES (930103,930002,930011,'Applicant')
                """);
            assertThat(accounts.hasOtherPartyReferences(930001L, 930011L)).isFalse();
            jdbc.update("""
                UPDATE respondent_account_parties SET associated_account_id=930011
                WHERE respondent_account_party_id=930102
                """);
            jdbc.update("""
                UPDATE respondent_accounts SET debtor_detail_id=930301,third_party_contact_id=930401
                WHERE respondent_account_id=930002
                """);
            assertThat(accounts.hasOtherPartyReferences(930001L, 930011L)).isTrue();
            assertThat(accounts.hasOtherDebtorReferences(930001L, 930301L)).isTrue();
            assertThat(accounts.hasOtherThirdPartyReferences(930001L, 930401L)).isTrue();
            assertThat(accounts.findRespondentAssociations(930002L)).hasSize(1)
                .first().satisfies(row -> {
                    assertThat(row.getRespondentAccountPartyId()).isEqualTo(930102);
                    assertThat(row.getPartyId()).isEqualTo(930011);
                });
        });
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void detectsCreditorReferencesAcrossBusinessUnits() {
        rollback(() -> {
            jdbc.update("""
                INSERT INTO business_units
                    (business_unit_id,business_unit_code,business_unit_name,business_unit_type,
                     opal_domain,welsh_language)
                VALUES (31004,'P787','Different test unit','Accounting Division','MAINTENANCE',false)
                """);
            jdbc.update("""
                INSERT INTO creditor_accounts
                    (creditor_account_id,business_unit_id,account_number,creditor_account_type,minor_creditor_party_id,
                     from_suspense,hold_payout,pay_by_bacs,third_party_contact_id,version_number)
                VALUES (930701,31004,'TEST-P11786-C','MN',930011,false,false,false,930401,1)
                """);
            assertThat(accounts.hasOtherPartyReferences(930001L, 930011L)).isTrue();
            assertThat(accounts.hasOtherThirdPartyReferences(930001L, 930401L)).isTrue();
        });
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void rootWriteLockExcludesAnIndependentWriter() throws Exception {
        var locked = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                accounts.findLockedById(930001L).orElseThrow();
                locked.countDown();
                await(release);
            }));
            assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();
            try {
                assertThatThrownBy(() -> new TransactionTemplate(transactions).executeWithoutResult(status -> {
                    jdbc.execute("SET LOCAL lock_timeout='250ms'");
                    accounts.findLockedById(930001L);
                })).isInstanceOf(org.springframework.dao.PessimisticLockingFailureException.class);
            } finally {
                release.countDown();
            }
            first.get(10, TimeUnit.SECONDS);
        }
    }

    private void rollback(Runnable action) {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            action.run();
            status.setRollbackOnly();
        });
    }

    @Test
    @JiraStory("PO-11786")
    @JiraEpic("PO-6507")
    void refusesVersionOverflowAndReturnsNoRowsForAnUnknownRoot() {
        rollback(() -> {
            jdbc.update("UPDATE respondent_accounts SET version_number=? WHERE respondent_account_id=930001",
                Long.MAX_VALUE);
            var root = accounts.findLockedById(930001L).orElseThrow();
            assertThatThrownBy(() -> accounts.advanceVersion(root, Long.MAX_VALUE))
                .isInstanceOf(org.springframework.dao.InvalidDataAccessApiUsageException.class);
            assertThat(accounts.updateAssociatedDetails(939999L, null, null)).isZero();
            assertThat(accounts.findRespondentAssociations(939999L)).isEmpty();
            assertThat(root.getVersionNumber()).isEqualTo(Long.MAX_VALUE);
        });
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(15, TimeUnit.SECONDS)) {
                throw new IllegalStateException("Timed out waiting for test coordination");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Test coordination interrupted", exception);
        }
    }
}
