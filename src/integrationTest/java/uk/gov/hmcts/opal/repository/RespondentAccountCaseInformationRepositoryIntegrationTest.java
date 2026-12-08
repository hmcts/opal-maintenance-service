package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.entity.RespondentAccountAssociationEntity;
import uk.gov.hmcts.opal.support.RespondentAccountCaseInformationDatabaseFixture;
import uk.gov.hmcts.opal.support.RespondentAccountSqlCaptureConfiguration;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import javax.sql.DataSource;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Transactional
@Import(RespondentAccountSqlCaptureConfiguration.class)
@TestPropertySource(properties = {"spring.flyway.locations=classpath:db/migration/ddl", "opal.redis.enabled=false",
    "management.health.redis.enabled=false", "launchdarkly.enabled=false"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class RespondentAccountCaseInformationRepositoryIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private DataSource dataSource;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private PlatformTransactionManager transactions;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private RespondentAccountCaseInformationRepository information;
    @Autowired
    private RespondentAccountWriteRepository accounts;
    @Autowired
    private RespondentAccountAssociationRepository associations;
    @Autowired
    private RespondentAccountSqlCaptureConfiguration.StatementCapture statements;

    @BeforeEach
    void prepare() {
        new RespondentAccountCaseInformationDatabaseFixture(dataSource, jdbc, transactions).reset();
        statements.clear();
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void sharesOneManagedAccountAndAdvancesItsVersionOnlyExplicitly() {
        final var account = accounts.findById(930001L).orElseThrow();
        var writable = information.findById(930001L).orElseThrow();
        assertThat(writable).isSameAs(account);
        writable.setAccountComment("Please use the new case reference.");
        entityManager.flush();
        assertThat(statements.accountUpdates()).hasSize(1).allSatisfy(sql ->
            assertThat(sql).contains("account_comment").doesNotContain("version_number", "casefile_type",
                "remo_reference", "ca_reference", "debtor_detail_id", "third_party_contact_id"));
        assertThat(account.getVersionNumber()).isEqualTo(7L);
        assertThat(information.findAccountComment(930001L).getFirst().getVersionNumber()).isEqualTo(7L);
        assertThat(accounts.advanceVersionIfCurrent(930001L, 7)).isEqualTo(8);
        assertThat(account.getVersionNumber()).isEqualTo(8L);
        assertThat(information.findById(930001L).orElseThrow()).isSameAs(account);
        assertThat(information.findAccountComment(930001L).getFirst().getVersionNumber()).isEqualTo(8L);
        entityManager.flush();
        assertThat(statements.accountUpdates()).hasSize(2);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void enumAndNullableMigratedTypeRoundTripWithoutChangingOtherFields() {
        jdbc.execute("ALTER TABLE public.respondent_accounts ALTER COLUMN casefile_type DROP NOT NULL");
        jdbc.update("UPDATE respondent_accounts SET casefile_type=NULL WHERE respondent_account_id=930001");
        assertThat(information.findCaseType(930001L).getFirst().getCasefileType()).isNull();
        var writable = information.findById(930001L).orElseThrow();
        writable.setCasefileType("REMO Out (CMS)");
        entityManager.flush();
        assertThat(information.findCaseType(930001L).getFirst().getCasefileType()).isEqualTo("REMO Out (CMS)");
        assertThat(statements.accountUpdates()).hasSize(1).allSatisfy(sql ->
            assertThat(sql).contains("casefile_type").doesNotContain("account_comment", "version_number"));
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void relationshipUsesExistingIdentityAndSequenceWithoutChangingTheMaster() {
        final var master = jdbc.queryForList("SELECT * FROM major_creditors ORDER BY major_creditor_id");
        var association = associations.findCentralAuthorities(930001L).getFirst();
        association.setAssociatedAccountId(931202L);
        entityManager.flush();
        assertThat(information.findAuthority(930001L).getFirst().getAuthorityAssociationId()).isEqualTo(931101L);
        associations.delete(association);
        entityManager.flush();
        var added = associations.save(RespondentAccountAssociationEntity.builder().respondentAccountId(930001L)
            .associatedAccountId(931201L).associationType("Central Authority").build());
        entityManager.flush();
        assertThat(added.getRespondentAccountPartyId()).isPositive().isNotEqualTo(931101L);
        assertThat(information.findAuthority(930001L).getFirst().getCentralAuthorityName())
            .isEqualTo("Paris Central Authority");
        assertThat(jdbc.queryForList("SELECT * FROM major_creditors ORDER BY major_creditor_id")).isEqualTo(master);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void snapshotRetainsDuplicateAndDanglingRelationshipsForTargetedChecks() {
        jdbc.update("INSERT INTO respondent_account_parties VALUES (931102,930001,999999,'Central Authority')");
        assertThat(information.findAuthority(930001L)).hasSize(2)
            .anySatisfy(row -> {
                assertThat(row.getCentralAuthorityId()).isEqualTo(999999L);
                assertThat(row.getCentralAuthorityName()).isNull();
            });
    }

    @ParameterizedTest
    @ValueSource(strings = {"case-type", "comment", "authority"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void eachEditorReadsItsValuesAndStoredRespondentContext(String editor) {
        var rows = findEditorRows(editor);
        assertThat(statements.accountSelects()).hasSize(1).allSatisfy(sql ->
            assertThat(sql).doesNotContain("public.parties"));
        assertThat(rows).hasSize(1);
        var row = rows.getFirst();
        assertThat(row.getRespondentAccountId()).isEqualTo(930001L);
        assertThat(row.getBusinessUnitId()).isEqualTo((short) 31003);
        assertThat(row.getVersionNumber()).isEqualTo(7L);
        assertThat(row.getRespondentPartyId()).isEqualTo(930011L);
        switch (editor) {
            case "case-type" -> assertThat(row.getCasefileType()).isEqualTo("REMO In");
            case "comment" -> assertThat(row.getAccountComment()).isEqualTo("Please quote the case reference.");
            case "authority" -> {
                assertThat(row.getAuthorityAssociationId()).isEqualTo(931101L);
                assertThat(row.getCentralAuthorityId()).isEqualTo(931201L);
                assertThat(row.getCentralAuthorityName()).isEqualTo("Paris Central Authority");
                assertThat(row.getRemoReference()).isEqualTo("FR/2026/00482");
                assertThat(row.getCaReference()).isEqualTo("CA/2026/01842");
            }
            default -> throw new AssertionError("Unknown editor");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"case-type", "comment", "authority"})
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void everyEditorPreservesAmbiguousRespondentRelationshipsForValidation(String editor) {
        jdbc.update("INSERT INTO respondent_account_parties VALUES (931102,930001,930012,'Respondent')");
        assertThat(findEditorRows(editor)).hasSize(2)
            .extracting(RespondentAccountCaseInformationProjection::getRespondentPartyId)
            .containsExactlyInAnyOrder(930011L, 930012L);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void unlockedVersionOperationRejectsStaleAndUnknownAccounts() {
        assertThatThrownBy(() -> accounts.advanceVersionIfCurrent(930001L, 6))
            .isInstanceOf(ObjectOptimisticLockingFailureException.class);
        assertThat(information.findAccountComment(930001L).getFirst().getVersionNumber()).isEqualTo(7L);
        assertThatThrownBy(() -> accounts.advanceVersionIfCurrent(939999L, 7))
            .isInstanceOf(ObjectOptimisticLockingFailureException.class);
    }

    @Test
    @JiraStory("PO-11801")
    @JiraEpic("PO-6507")
    void readsOnlyTheGoverningVersionForFailureClassification() {
        assertThat(information.findVersionNumber(930001L)).contains(7L);
        assertThat(information.findVersionNumber(939999L)).isEmpty();
        assertThat(statements.accountSelects()).hasSize(2).allSatisfy(sql ->
            assertThat(sql).contains("version_number")
                .doesNotContain("account_comment", "casefile_type", "remo_reference", "ca_reference", "join"));
    }

    private List<RespondentAccountCaseInformationProjection> findEditorRows(String editor) {
        return switch (editor) {
            case "case-type" -> information.findCaseType(930001L);
            case "comment" -> information.findAccountComment(930001L);
            case "authority" -> information.findAuthority(930001L);
            default -> throw new AssertionError("Unknown editor");
        };
    }
}
