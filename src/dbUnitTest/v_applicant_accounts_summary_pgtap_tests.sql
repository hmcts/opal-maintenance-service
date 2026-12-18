/**
 * OPAL Program
 *
 * MODULE      : v_applicant_accounts_summary_pgtap_tests.sql
 * DESCRIPTION : Verify the Applicant accounts summary view and its published case mappings.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                Ticket        Nature of Change
 * ----------  --------------------  ------------  ----------------------------------------
 * 17/12/2026  Senna Semakula-Buuza  PO-11809      Initial pgTAP test suite.
 */

-- OPAL-DB-UPGRADE {"id":"applicant_accounts_summary.create","candidate":"ddl/V1_84__create_v_applicant_accounts_summary.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_applicant_accounts_summary"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"applicant_accounts_summary.current"}}
\set ON_ERROR_STOP 1

\if :{?opal_assertion_group}
\else
    \set opal_assertion_group applicant_accounts_summary.current
\endif
SELECT :'opal_assertion_group' = 'applicant_accounts_summary.current' AS supported_group \gset
\if :supported_group
\else
    DO $group$ BEGIN RAISE EXCEPTION 'Unknown Applicant summary assertion group'; END; $group$;
\endif

BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SELECT plan(4);

-- -----------------------------------------------------------------------------
-- Scenario: The migrated schema exposes the Applicant summary.
-- Setup: Flyway applies the Maintenance migration inventory.
-- Expected: The ordinary view has the exact ordered projection and omits banking columns.
-- -----------------------------------------------------------------------------
SELECT has_view('public', 'v_applicant_accounts_summary', 'Applicant accounts summary view exists');

SELECT results_eq(
    $$SELECT a.attname::text COLLATE "default", format_type(a.atttypid, a.atttypmod) COLLATE "default"
        FROM pg_catalog.pg_attribute AS a
       WHERE a.attrelid = 'public.v_applicant_accounts_summary'::regclass
         AND a.attnum > 0 AND NOT a.attisdropped
       ORDER BY a.attnum$$,
    $$VALUES ('applicant_account_id', 'bigint'),
             ('applicant_account_party_id', 'bigint'),
             ('party_id', 'bigint'),
             ('account_number', 'character varying(20)'),
             ('version_number', 'bigint'),
             ('pay_by_bacs', 'boolean'),
             ('is_creditor', 'boolean'),
             ('organisation', 'boolean'),
             ('organisation_name', 'character varying(80)'),
             ('title', 'character varying(20)'),
             ('forenames', 'character varying(50)'),
             ('surname', 'character varying(50)'),
             ('birth_date', 'date'),
             ('restrict_personal_information', 'boolean'),
             ('address_line_1', 'character varying(35)'),
             ('address_line_2', 'character varying(35)'),
             ('address_line_3', 'character varying(35)'),
             ('address_line_4', 'character varying(35)'),
             ('address_line_5', 'character varying(35)'),
             ('postcode', 'character varying(10)'),
             ('country_id', 'bigint'),
             ('email_1', 'character varying(80)'),
             ('email_2', 'character varying(80)'),
             ('main_telephone_number', 'character varying(35)'),
             ('other_telephone_number', 'character varying(35)'),
             ('third_party_name', 'character varying(40)'),
             ('third_party_relationship', 'character varying(40)'),
             ('third_party_reference', 'character varying(40)'),
             ('third_party_address_line_1', 'character varying(35)'),
             ('third_party_address_line_2', 'character varying(35)'),
             ('third_party_address_line_3', 'character varying(35)'),
             ('third_party_address_line_4', 'character varying(35)'),
             ('third_party_address_line_5', 'character varying(35)'),
             ('third_party_postcode', 'character varying(10)'),
             ('third_party_country_id', 'bigint'),
             ('respondent_account_id', 'bigint'),
             ('respondent_account_number', 'character varying(20)'),
             ('respondent_party_id', 'bigint'),
             ('respondent_title', 'character varying(20)'),
             ('respondent_forenames', 'character varying(50)'),
             ('respondent_surname', 'character varying(50)'),
             ('respondent_restrict_personal_information', 'boolean')$$,
    'exposes the 42 columns in order with exact PostgreSQL types'
);

-- -----------------------------------------------------------------------------
-- Scenario: Three published cases link to their own Applicant and Respondent.
-- Setup: A is an individual with a contact and null organisation flag. B is an
--        organisation with a contact. C is an individual without a contact.
--        A's Respondent party ID equals B's Applicant creditor account ID.
-- Expected: Each association appears once with its own parties. Only A exposes
--           third-party details.
-- -----------------------------------------------------------------------------
INSERT INTO public.business_units (
    business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language
) VALUES (31809, 'S809', 'Synthetic summary unit', 'Area', FALSE);

INSERT INTO public.countries (
    country_id, cjs_code, country_name, date_used_from, active
) VALUES (-11809001, 31809, 'Synthetic summary country', DATE '2000-01-01', TRUE);

INSERT INTO public.maintenance_applications (
    application_id, application_code, application_title, application_group, active, date_used_from
) VALUES (-31809, 'S809', 'Synthetic summary application', 'Synthetic', TRUE, DATE '2000-01-01');

INSERT INTO public.respondent_accounts (
    respondent_account_id, business_unit_id, account_number, application_id, account_balance,
    orders_balance, orders_amount, payment_period, total_arrears, account_status,
    last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
    credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement,
    version_number
)
SELECT fixture.id, 31809, fixture.account_number, -31809, 0, 0, 0, 'Monthly', 0, 'L',
       TIMESTAMP '2025-01-01', TIMESTAMP '2025-01-01', FALSE, 0, 0, 'REMO In', FALSE, 'None', 'Court', 1
FROM (VALUES (-11809101, 'S809-R-A'), (-11809102, 'S809-R-B'), (-11809103, 'S809-R-C'))
    AS fixture(id, account_number);

INSERT INTO public.draft_casefiles (
    draft_casefile_id, business_unit_id, created_date, submitted_by, submitted_by_name,
    casefile, casefile_snapshot, casefile_type, casefile_status, casefile_status_date,
    timeline_data, account_number, account_id, version_number
)
SELECT fixture.id, 31809, TIMESTAMP '2025-01-01', 'fixture', 'Synthetic Submitter',
       '{}'::json, '{}'::json, 'REMO In', 'PUBLISHED', TIMESTAMP '2025-01-02',
       '[]'::json, fixture.account_number, fixture.respondent_id, 1
FROM (VALUES
    (-11809011, 'S809-R-A', -11809101),
    (-11809012, 'S809-R-B', -11809102),
    (-11809013, 'S809-R-C', -11809103)
) AS fixture(id, account_number, respondent_id);

INSERT INTO public.parties (
    party_id, organisation, organisation_name, title, forenames, surname, birth_date,
    restrict_personal_information, address_line_1, address_line_2, address_line_3, address_line_4,
    address_line_5, postcode, country_id, email_1, email_2, main_telephone_number,
    other_telephone_number, account_type
) VALUES
    (-11809401, NULL, NULL, 'Dr', 'Fixture A', 'Applicant A', DATE '1990-01-02', TRUE,
     'A line 1', 'A line 2', 'A line 3', 'A line 4', 'A line 5', 'A-POST', -11809001,
     'a-main@example.invalid', 'a-other@example.invalid', '01632960001', '01632960002', 'Minor Creditor'),
    (-11809402, TRUE, 'Fixture Organisation B', NULL, NULL, NULL, NULL, FALSE,
     'B line 1', NULL, NULL, NULL, NULL, 'B-POST', -11809001,
     'b-main@example.invalid', NULL, '01632960003', NULL, 'Minor Creditor'),
    (-11809403, FALSE, NULL, NULL, 'Fixture C', 'Applicant C', NULL, FALSE,
     'C line 1', NULL, NULL, NULL, NULL, NULL, -11809001,
     NULL, 'c-other@example.invalid', NULL, '01632960004', 'Minor Creditor');

INSERT INTO public.parties (
    party_id, organisation, title, forenames, surname, address_line_1,
    restrict_personal_information, country_id, account_type
) VALUES
    (-11809302, FALSE, 'Mr', 'Fixture RA', 'Respondent A', 'R line A', FALSE, -11809001, 'Respondent'),
    (-11809412, FALSE, 'Ms', 'Fixture RB', 'Respondent B', 'R line B', TRUE, -11809001, 'Respondent'),
    (-11809413, FALSE, NULL, 'Fixture RC', 'Respondent C', 'R line C', FALSE, -11809001, 'Respondent');

INSERT INTO public.third_party_contact (
    third_party_contact_id, name_organisation, relationship, reference, address_line_1,
    address_line_2, address_line_3, address_line_4, address_line_5, postcode, country
) VALUES
    (-11809601, 'Fixture Contact A', 'Representative', 'REF-A', 'T line 1',
     'T line 2', 'T line 3', 'T line 4', 'T line 5', 'T-POST', -11809001),
    (-11809602, 'Fixture Contact B', 'Representative', 'REF-B', 'U line 1',
     'U line 2', 'U line 3', 'U line 4', 'U line 5', 'U-POST', -11809001);

INSERT INTO public.creditor_accounts (
    creditor_account_id, business_unit_id, account_number, creditor_account_type, minor_creditor_party_id,
    from_suspense, hold_payout, pay_by_bacs, third_party_contact_id, version_number
) VALUES
    (-11809301, 31809, 'S809-A-A', 'MN', -11809401, FALSE, FALSE, TRUE, -11809601, 11),
    (-11809302, 31809, 'S809-A-B', 'MN', -11809402, FALSE, TRUE, FALSE, -11809602, NULL),
    (-11809303, 31809, 'S809-A-C', 'MN', -11809403, FALSE, FALSE, FALSE, NULL, 13);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id, respondent_account_id, associated_account_id, association_type
) VALUES
    (-11809211, -11809101, -11809302, 'Respondent'),
    (-11809212, -11809102, -11809412, 'Respondent'),
    (-11809213, -11809103, -11809413, 'Respondent'),
    (-11809201, -11809101, -11809301, 'Applicant'),
    (-11809202, -11809102, -11809302, 'Applicant'),
    (-11809203, -11809103, -11809303, 'Applicant');

-- -----------------------------------------------------------------------------
-- Scenario: Creditor eligibility belongs to the case and creditor pair.
-- Setup: A has two completed and expired terms. B's creditor has a term only
--        on A, and B has a term for C's creditor.
-- Expected: A is eligible and appears once. B and C each appear once and are ineligible.
-- -----------------------------------------------------------------------------
INSERT INTO public.results (
    result_id, result_title, order_term, enforcement_result, case_result, active, order_accruing,
    requires_creditor, enforcement_hold, requires_enforcer, generates_hearing, generates_warrant,
    lists_monies, requires_employment_data, allow_additional_action, manual_enforcement, auto_enforcement
) VALUES ('S809', 'Synthetic summary order term', TRUE, FALSE, FALSE, TRUE, FALSE,
          TRUE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE);

INSERT INTO public.order_terms (
    order_terms_id, respondent_account_id, creditor_account_id, result_id,
    posted_date, imposed_date, imposed_amount, completed, expiry_date, expiry_terms
) VALUES
    (-11809501, -11809101, -11809301, 'S809', '2025-01-02', '2025-01-02', 50, TRUE, '2025-02-01', TRUE),
    (-11809502, -11809101, -11809301, 'S809', '2025-01-02', '2025-01-02', 60, TRUE, '2025-02-01', TRUE),
    (-11809503, -11809101, -11809302, 'S809', '2025-01-02', '2025-01-02', 70, FALSE, NULL, FALSE),
    (-11809504, -11809102, -11809303, 'S809', '2025-01-02', '2025-01-02', 80, FALSE, NULL, FALSE);

SELECT results_eq(
    $$SELECT jsonb_build_array(
                 applicant_account_id, applicant_account_party_id, party_id, account_number, version_number,
                 pay_by_bacs, organisation, organisation_name, title, forenames, surname, birth_date,
                 restrict_personal_information, address_line_1, address_line_2, address_line_3, address_line_4,
                 address_line_5, postcode, country_id, email_1, email_2, main_telephone_number,
                 other_telephone_number, third_party_name, third_party_relationship, third_party_reference,
                 third_party_address_line_1, third_party_address_line_2, third_party_address_line_3,
                 third_party_address_line_4, third_party_address_line_5, third_party_postcode, third_party_country_id,
                 respondent_account_id, respondent_account_number, respondent_party_id, respondent_title,
                 respondent_forenames, respondent_surname, respondent_restrict_personal_information)
        FROM public.v_applicant_accounts_summary
       WHERE respondent_account_id IN (-11809101, -11809102, -11809103)
       ORDER BY applicant_account_party_id$$,
    $$VALUES
        ('[-11809303, -11809203, -11809403, "S809-A-C", 13, false, false, null, null,
           "Fixture C", "Applicant C", null, false, "C line 1", null, null, null, null, null,
           -11809001, null, "c-other@example.invalid", null, "01632960004",
           null, null, null, null, null, null, null, null, null, null,
           -11809103, "S809-R-C", -11809413, null, "Fixture RC", "Respondent C", false]'::jsonb),
        ('[-11809302, -11809202, -11809402, "S809-A-B", null, false, true, "Fixture Organisation B", null,
           null, null, null, false, "B line 1", null, null, null, null, "B-POST",
           -11809001, "b-main@example.invalid", null, "01632960003", null,
           null, null, null, null, null, null, null, null, null, null,
           -11809102, "S809-R-B", -11809412, "Ms", "Fixture RB", "Respondent B", true]'::jsonb),
        ('[-11809301, -11809201, -11809401, "S809-A-A", 11, true, null, null, "Dr",
           "Fixture A", "Applicant A", "1990-01-02", true, "A line 1", "A line 2", "A line 3",
           "A line 4", "A line 5", "A-POST", -11809001, "a-main@example.invalid", "a-other@example.invalid",
           "01632960001", "01632960002", "Fixture Contact A", "Representative", "REF-A",
           "T line 1", "T line 2", "T line 3", "T line 4", "T line 5", "T-POST", -11809001,
           -11809101, "S809-R-A", -11809302, "Mr", "Fixture RA", "Respondent A", false]'::jsonb)$$,
    'returns exactly the linked parties and optional third-party fields for the three cases'
);

SELECT results_eq(
    $$SELECT applicant_account_party_id, is_creditor
        FROM public.v_applicant_accounts_summary
       WHERE respondent_account_id IN (-11809101, -11809102, -11809103)
       ORDER BY applicant_account_party_id$$,
    $$VALUES (-11809203::bigint, FALSE), (-11809202::bigint, FALSE), (-11809201::bigint, TRUE)$$,
    'qualifies only the matching case and creditor pair without multiplying rows'
);

SELECT * FROM finish();
ROLLBACK;
