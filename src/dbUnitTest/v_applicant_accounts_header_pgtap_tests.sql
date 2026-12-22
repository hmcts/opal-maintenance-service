/**
 * OPAL Program
 *
 * MODULE      : v_applicant_accounts_header_pgtap_tests.sql
 * DESCRIPTION : Verify the published Applicant account header view.
 * CHANGE HISTORY:
 * Date        Author                Ticket    Nature of Change
 * ----------  --------------------  --------  ---------------------------------
 * 16/12/2026  Senna Semakula-Buuza  PO-11806  Verify the Applicant header view.
 */
-- OPAL-DB-UPGRADE {"id":"applicant_accounts_header.create","candidate":"ddl/V1_86__create_v_applicant_accounts_header.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_applicant_accounts_header"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"applicant_accounts_header.current"}}
\set ON_ERROR_STOP 1
\if :{?opal_assertion_group}
\else
    \set opal_assertion_group applicant_accounts_header.current
\endif
SELECT :'opal_assertion_group' = 'applicant_accounts_header.current' AS supported_group \gset
\if :supported_group
\else
    DO $group$ BEGIN RAISE EXCEPTION 'Unknown Applicant header assertion group'; END; $group$;
\endif

BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SELECT plan(5);

-- -----------------------------------------------------------------------------
-- Scenario: The migrated schema exposes the Applicant account header view.
-- Setup: Flyway applies the selected Maintenance migration inventory.
-- Expected: The ordinary view exposes the documented column names and types in order.
-- -----------------------------------------------------------------------------
SELECT has_view('public', 'v_applicant_accounts_header', 'Applicant account header view exists');

SELECT results_eq(
    $$SELECT a.attname::text COLLATE "default", format_type(a.atttypid, a.atttypmod) COLLATE "default"
        FROM pg_catalog.pg_attribute AS a
       WHERE a.attrelid = 'public.v_applicant_accounts_header'::regclass
         AND a.attnum > 0 AND NOT a.attisdropped
       ORDER BY a.attnum$$,
    $$VALUES ('applicant_account_id', 'bigint'),
             ('respondent_account_id', 'bigint'),
             ('applicant_account_party_id', 'bigint'),
             ('party_id', 'bigint'),
             ('account_number', 'character varying(20)'),
             ('business_unit_id', 'smallint'),
             ('business_unit_code', 'character varying(4)'),
             ('version_number', 'bigint'),
             ('organisation', 'boolean'),
             ('title', 'character varying(20)'),
             ('forenames', 'character varying(50)'),
             ('surname', 'character varying(50)'),
             ('organisation_name', 'character varying(80)'),
             ('is_creditor', 'boolean'),
             ('awaiting_payout', 'numeric'),
             ('hold_payout', 'boolean')$$,
    'exposes the 16 columns in order with their exact PostgreSQL types');

-- -----------------------------------------------------------------------------
-- Scenario: Three published casefiles have distinct Applicant identities.
-- Setup: Insert final live account graphs with explicit synthetic IDs and a
--        Minor Creditor on case B's order term. Its ID also identifies a
--        Central Authority in the separate Major Creditor domain.
-- Expected: The header preserves the identity, name, unit, version and hold
--           values of each Applicant and excludes other associations.
-- -----------------------------------------------------------------------------
INSERT INTO public.business_units (
    business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language
) VALUES (31806, 'H806', 'Synthetic header unit', 'Area', FALSE);

INSERT INTO public.countries (
    country_id, cjs_code, country_name, date_used_from, active
) VALUES (-11806001, 31806, 'Synthetic header country', DATE '2000-01-01', TRUE);

INSERT INTO public.maintenance_applications (
    application_id, application_code, application_title, application_group, active, date_used_from
) VALUES (-31806, 'H806', 'Synthetic header application', 'Synthetic', TRUE, DATE '2000-01-01');

INSERT INTO public.results (
    result_id, result_title, order_term, enforcement_result, case_result, active, order_accruing,
    requires_creditor, enforcement_hold, requires_enforcer, generates_hearing, generates_warrant,
    lists_monies, requires_employment_data, allow_additional_action, manual_enforcement, auto_enforcement
) VALUES ('H806', 'Synthetic header order term', TRUE, FALSE, FALSE, TRUE, FALSE,
          TRUE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE, FALSE);

INSERT INTO public.respondent_accounts (
    respondent_account_id, business_unit_id, account_number, application_id, account_balance,
    orders_balance, orders_amount, payment_period, total_arrears, account_status,
    last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
    credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement,
    version_number
)
SELECT fixture.id, 31806, fixture.account_number, -31806, 0, 0, 0, 'Monthly', 0, 'L',
       TIMESTAMP '2025-01-01', TIMESTAMP '2025-01-01', FALSE, 0, 0, 'REMO In', FALSE, 'None', 'Court', 1
FROM (VALUES
    (-11806101, 'H806-R-A'),
    (-11806102, 'H806-R-B'),
    (-11806103, 'H806-R-C')
) AS fixture(id, account_number);

INSERT INTO public.draft_casefiles (
    draft_casefile_id, business_unit_id, created_date, submitted_by, submitted_by_name,
    casefile, casefile_snapshot, casefile_type, casefile_status, casefile_status_date,
    timeline_data, account_number, account_id, version_number
)
SELECT fixture.id, 31806, TIMESTAMP '2025-01-01', 'fixture', 'Synthetic Submitter',
       '{}'::json, '{}'::json, 'REMO In', 'PUBLISHED', TIMESTAMP '2025-01-02',
       '[]'::json, fixture.account_number, fixture.respondent_id, 1
FROM (VALUES
    (-11806011, 'H806-R-A', -11806101),
    (-11806012, 'H806-R-B', -11806102),
    (-11806013, 'H806-R-C', -11806103)
) AS fixture(id, account_number, respondent_id);

INSERT INTO public.parties (
    party_id, organisation, title, forenames, surname, organisation_name, address_line_1,
    restrict_personal_information, country_id, account_type
) VALUES
    (-11806411, FALSE, NULL, 'Fixture', 'Respondent A', NULL, 'Synthetic Road', FALSE, -11806001, 'Respondent'),
    (-11806412, FALSE, NULL, 'Fixture', 'Respondent B', NULL, 'Synthetic Road', FALSE, -11806001, 'Respondent'),
    (-11806413, FALSE, NULL, 'Fixture', 'Respondent C', NULL, 'Synthetic Road', FALSE, -11806001, 'Respondent'),
    (-11806401, FALSE, 'Dr', 'Fixture', 'Applicant A', NULL, 'Synthetic Road', FALSE, -11806001, 'Minor Creditor'),
    (-11806402, TRUE, NULL, NULL, NULL, 'Fixture Organisation B', 'Synthetic Road', FALSE, -11806001, 'Minor Creditor'),
    (-11806403, FALSE, NULL, 'Fixture', 'Applicant C', NULL, 'Synthetic Road', FALSE, -11806001, 'Minor Creditor'),
    (-11806404, FALSE, NULL, 'Fixture', 'Creditor B', NULL, 'Synthetic Road', FALSE, -11806001, 'Minor Creditor');

INSERT INTO public.creditor_accounts (
    creditor_account_id, business_unit_id, account_number, creditor_account_type, minor_creditor_party_id,
    from_suspense, hold_payout, pay_by_bacs, version_number
) VALUES
    (-11806301, 31806, 'H806-A-A', 'MN', -11806401, FALSE, FALSE, FALSE, 11),
    (-11806302, 31806, 'H806-A-B', 'MN', -11806402, FALSE, TRUE, FALSE, NULL),
    (-11806303, 31806, 'H806-A-C', 'MN', -11806403, FALSE, FALSE, FALSE, 13),
    (-11806304, 31806, 'H806-M-B', 'MN', -11806404, FALSE, FALSE, FALSE, 14);

-- Reuse the numeric ID across the two account domains to catch an untyped join.
INSERT INTO public.major_creditors (
    major_creditor_id, business_unit_id, major_creditor_code, name, address_line_1, active, central_authority
) VALUES (-11806304, 31806, 'H806', 'Synthetic Central Authority', 'Synthetic Road', TRUE, TRUE);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id, respondent_account_id, associated_account_id, association_type
) VALUES
    (-11806211, -11806101, -11806411, 'Respondent'),
    (-11806212, -11806102, -11806412, 'Respondent'),
    (-11806213, -11806103, -11806413, 'Respondent'),
    (-11806201, -11806101, -11806301, 'Applicant'),
    (-11806202, -11806102, -11806302, 'Applicant'),
    (-11806203, -11806103, -11806303, 'Applicant'),
    (-11806214, -11806102, -11806304, 'Central Authority');

-- -----------------------------------------------------------------------------
-- Scenario: Eligibility belongs to the pair of case and creditor accounts.
-- Setup: A has two own terms and four mixed-state payments. B has a payment,
--        a term for its creditor on A, and a Minor Creditor term on its own
--        case. C's only term is completed and expired, with no payments.
-- Expected: A totals 15.50 once, B keeps a NULL amount, and C qualifies at zero.
-- -----------------------------------------------------------------------------
INSERT INTO public.order_terms (
    order_terms_id, respondent_account_id, creditor_account_id, result_id,
    posted_date, imposed_date, imposed_amount, completed, expiry_date, expiry_terms
) VALUES
    (-11806501, -11806101, -11806301, 'H806', '2025-01-02', '2025-01-02', 50, FALSE, NULL, FALSE),
    (-11806502, -11806101, -11806301, 'H806', '2025-01-02', '2025-01-02', 60, TRUE, '2025-02-01', TRUE),
    (-11806503, -11806101, -11806302, 'H806', '2025-01-02', '2025-01-02', 70, FALSE, NULL, FALSE),
    (-11806504, -11806102, -11806304, 'H806', '2025-01-02', '2025-01-02', 80, FALSE, NULL, FALSE),
    (-11806505, -11806103, -11806303, 'H806', '2025-01-02', '2025-01-02', 90, TRUE, '2025-02-01', TRUE);

INSERT INTO public.creditor_transactions (
    creditor_transaction_id, creditor_account_id, posted_date, transaction_type,
    transaction_amount, payment_processed
) VALUES
    (-11806601, -11806301, '2020-01-01', 'BACS', 10.00, FALSE),
    (-11806602, -11806301, '2026-12-01', 'CHEQUE', 5.50, FALSE),
    (-11806603, -11806301, '2026-12-01', 'BACS', 100.00, TRUE),
    (-11806604, -11806301, '2026-12-01', 'CHEQUE', 200.00, NULL),
    (-11806605, -11806302, '2026-12-01', 'BACS', 40.00, FALSE);

SELECT results_eq(
    $$SELECT jsonb_build_array(applicant_account_id, respondent_account_id, applicant_account_party_id,
                              party_id, account_number, business_unit_id, business_unit_code, version_number,
                              organisation, title, forenames, surname, organisation_name, hold_payout)
        FROM public.v_applicant_accounts_header
       WHERE respondent_account_id IN (-11806101, -11806102, -11806103)
       ORDER BY respondent_account_id DESC$$,
    $$VALUES ('[-11806301,-11806101,-11806201,-11806401,"H806-A-A",31806,"H806",11,
               false,"Dr","Fixture","Applicant A",null,false]'::jsonb),
             ('[-11806302,-11806102,-11806202,-11806402,"H806-A-B",31806,"H806",null,
               true,null,null,null,"Fixture Organisation B",true]'::jsonb),
             ('[-11806303,-11806103,-11806203,-11806403,"H806-A-C",31806,"H806",13,
               false,null,"Fixture","Applicant C",null,false]'::jsonb)$$,
    'preserves each published Applicant identity and stored header values');

SELECT results_eq(
    $$SELECT is_creditor, awaiting_payout
        FROM public.v_applicant_accounts_header
       WHERE respondent_account_id IN (-11806101, -11806102, -11806103)
       ORDER BY respondent_account_id DESC$$,
    $$VALUES (TRUE, 15.50::numeric), (FALSE, NULL::numeric), (TRUE, 0::numeric)$$,
    'requires a same-case creditor match and sums unprocessed payments once, with distinct zero and NULL outcomes');

SELECT bag_eq(
    $$SELECT applicant_account_party_id
        FROM public.v_applicant_accounts_header
       WHERE respondent_account_id IN (-11806101, -11806102, -11806103)$$,
    $$VALUES (-11806201::bigint), (-11806202::bigint), (-11806203::bigint)$$,
    'returns one row for each Applicant association and no other case rows');

SELECT * FROM finish();
ROLLBACK;
