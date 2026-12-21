package uk.gov.hmcts.opal.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.util.List;

public record RespondentAccountPartyReplacementDatabaseFixture(DataSource dataSource, JdbcTemplate jdbc,
                                                               PlatformTransactionManager transactions) {

    public void installAuditProvider() {
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            // Flyway supplies the catalogue table; the remaining audit provider is still test-owned.
            requireColumns("amendment_fields", List.of("field_code", "data_item"));
            int tables = jdbc.queryForObject("""
                SELECT (to_regclass('public.amendments') IS NOT NULL)::integer
                     + (to_regclass('public.v_audit_respondent_accounts') IS NOT NULL)::integer
                """, Integer.class);
            int procedures = jdbc.queryForObject("""
                SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
                WHERE n.nspname = 'public' AND p.proname IN ('p_audit_initialise', 'p_audit_finalise')
                """, Integer.class);
            boolean creditorViewPresent = jdbc.queryForObject(
                "SELECT to_regclass('public.v_audit_creditor_accounts') IS NOT NULL", Boolean.class);
            Integer ownedVersion = ownedProviderVersion();
            if (tables == 0 && procedures == 0) {
                if (creditorViewPresent) {
                    throw new IllegalStateException("Partial creditor audit provider must not be replaced");
                }
                installTelephones();
                apply("respondent_account_audit_fixture.sql");
            } else if (tables != 2 || procedures != 2 || !compatibleSignatures()) {
                throw new IllegalStateException("Partial or incompatible audit provider must not be replaced");
            } else if (ownedVersion != null && ownedVersion == 2) {
                // Only our recognised old fixture may receive the additive creditor capability.
                if (creditorViewPresent) {
                    throw new IllegalStateException("Old fixture does not own an existing creditor audit view");
                }
                apply("respondent_account_audit_fixture.sql");
            } else if (ownedVersion != null && ownedVersion != 3) {
                throw new IllegalStateException("Unknown owned audit provider version must not be replaced");
            } else if (ownedVersion != null && !creditorViewPresent) {
                throw new IllegalStateException("Owned creditor audit capability is incomplete");
            }
            requireColumns("amendments", List.of("amendment_id", "business_unit_id", "associated_record_type",
                "associated_record_id", "amended_date", "amended_by", "field_code", "old_value", "new_value",
                "function_code"));
            requireColumns("v_audit_respondent_accounts", List.of("respondent_account_id", "party_party_id"));
        });
    }

    private Integer ownedProviderVersion() {
        if (jdbc.queryForObject("SELECT to_regclass('account_details_contract_fixture.audit_provider') IS NULL",
            Boolean.class)) {
            return null;
        }
        return jdbc.queryForObject("""
            SELECT provider_version FROM account_details_contract_fixture.audit_provider
            WHERE provider_key='PO-11786-respondent-audit'
            """, Integer.class);
    }

    public void reset() {
        installAuditProvider();
        new TransactionTemplate(transactions).executeWithoutResult(status -> {
            final var generatedDebtors = jdbc.queryForList("""
                SELECT debtor_detail_id FROM public.respondent_accounts
                WHERE respondent_account_id BETWEEN 930001 AND 930099 AND debtor_detail_id IS NOT NULL
                """, Long.class);
            final var generatedContacts = jdbc.queryForList("""
                SELECT third_party_contact_id FROM public.respondent_accounts
                WHERE respondent_account_id BETWEEN 930001 AND 930099 AND third_party_contact_id IS NOT NULL
                """, Long.class);
            jdbc.update("""
                DELETE FROM public.amendments WHERE associated_record_type = 'respondent_accounts'
                AND (associated_record_id IN ('930001','930002','9007199254741993')
                    OR associated_record_id ~ '^9300[0-9][0-9]$')
                """);
            jdbc.update("""
                DELETE FROM public.respondent_account_parties
                WHERE respondent_account_id BETWEEN 930001 AND 930099
                    OR respondent_account_id = 9007199254741993
                """);
            jdbc.update("DELETE FROM public.creditor_accounts WHERE creditor_account_id BETWEEN 930701 AND 930799");
            jdbc.update("""
                DELETE FROM public.aliases
                WHERE party_id BETWEEN 930011 AND 930099 OR party_id = 9007199254741997
                """);
            jdbc.update("""
                DELETE FROM public.respondent_accounts
                WHERE respondent_account_id BETWEEN 930001 AND 930099 OR respondent_account_id = 9007199254741993
                """);
            jdbc.update("""
                DELETE FROM public.parties
                WHERE party_id BETWEEN 930011 AND 930099 OR party_id = 9007199254741997
                """);
            jdbc.update("DELETE FROM public.debtor_detail WHERE debtor_detail_id BETWEEN 930301 AND 930399");
            jdbc.update("""
                DELETE FROM public.third_party_contact
                WHERE third_party_contact_id BETWEEN 930401 AND 930499
                """);
            generatedDebtors.forEach(id ->
                jdbc.update("DELETE FROM public.debtor_detail WHERE debtor_detail_id=?", id));
            generatedContacts.forEach(id -> jdbc.update(
                "DELETE FROM public.third_party_contact WHERE third_party_contact_id=?", id));
            jdbc.update("DELETE FROM public.maintenance_applications WHERE application_id = 31003");
            jdbc.update("DELETE FROM public.business_units WHERE business_unit_id = 31003");
            jdbc.update("DELETE FROM public.countries WHERE country_id IN (930021,930022)");
            apply("respondent-party-replacement-test-data.sql");
        });
    }

    private void installTelephones() {
        int columns = jdbc.queryForObject("""
            SELECT count(*) FROM information_schema.columns WHERE table_schema = 'public'
            AND table_name = 'parties' AND column_name IN ('main_telephone_number', 'other_telephone_number')
            """, Integer.class);
        if (columns == 0) {
            apply("provisional-respondent-party.sql");
        } else if (columns != 2) {
            throw new IllegalStateException("Partial Party telephone delivery must not be replaced");
        }
    }

    private boolean compatibleSignatures() {
        return jdbc.queryForObject("""
            SELECT count(*) = 2 FROM pg_proc
            WHERE oid IN (
                to_regprocedure('public.p_audit_initialise(bigint,public.t_associated_record_type_enum)'),
                to_regprocedure('public.p_audit_finalise(bigint,public.t_associated_record_type_enum,'
                    || 'smallint,character varying,character varying)')
            ) AND prokind = 'p' AND proargmodes IS NULL
            """, Boolean.class);
    }

    private void requireColumns(String table, List<String> required) {
        var columns = jdbc.queryForList("""
            SELECT column_name FROM information_schema.columns WHERE table_schema = 'public' AND table_name = ?
            """, String.class, table);
        if (!columns.containsAll(required)) {
            throw new IllegalStateException("Existing audit provider has an incompatible shape");
        }
    }

    private void apply(String filename) {
        var script = new ResourceDatabasePopulator(new ClassPathResource("db/account-details/" + filename));
        script.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        script.execute(dataSource);
    }
}
