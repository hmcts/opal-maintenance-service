/**
 * OPAL Program
 *
 * MODULE      : p_audit_initialise_pgtap_tests.sql
 * DESCRIPTION : Verify provisional Respondent before-image scope, replacement and rollback.
 *
 * CHANGE HISTORY:
 * Date        Author    Ticket    Nature of Change
 * ----------  --------  --------  ----------------------------------------
 * 30/11/2026  tonymort  PO-11786  Initial provisional audit provider test coverage.
 * 03/12/2026  tonymort  PO-11801  Verify case-information before-image scope.
 */

\set ON_ERROR_STOP 1
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';
SET LOCAL statement_timeout = '30s';
ALTER TABLE public.parties
    ADD COLUMN IF NOT EXISTS main_telephone_number VARCHAR(35),
    ADD COLUMN IF NOT EXISTS other_telephone_number VARCHAR(35);
\ir respondent_account_audit_fixture.sql

INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
VALUES (930021, 31013, 'United Kingdom', DATE '2000-01-01', true),
       (930022, 31014, 'France', DATE '2000-01-01', true);
INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, opal_domain, welsh_language)
VALUES (31003, 'P786', 'West Midlands test unit', 'Accounting Division', 'MAINTENANCE', false);
INSERT INTO public.maintenance_applications
    (application_id, application_code, application_title, application_group, active, date_used_from)
VALUES (31003, 'P11786', 'Account amendment test application', 'Test', true, DATE '2026-01-01');
INSERT INTO public.debtor_detail
    (debtor_detail_id, employer_name, employer_address_line_1, employer_postcode, employer_country_id,
     employee_reference, employer_email, employer_telephone, other_personal_information)
VALUES (930301, 'Westbrook Engineering Ltd', 'Unit 5 Riverside Business Park', 'B24 9QR', 930021,
        'EMP-04217', 'payroll.westbrook@example.com', '01632 960042', 'Prefers correspondence by email.');
INSERT INTO public.third_party_contact
    (third_party_contact_id, name_organisation, relationship, reference, address_line_1, postcode, country, version_number)
VALUES (930401, 'Harriet Evans', 'Solicitor', 'HE/DT/2026/014', '18 Market Street', 'B3 2LF', 930021, 2);
INSERT INTO public.parties
    (party_id, organisation, title, forenames, surname, birth_date, national_insurance_number,
     address_line_1, address_line_2, address_line_3, postcode, country_id, email_1,
     main_telephone_number, restrict_personal_information, account_type, last_changed_date)
VALUES
    (930011, false, 'Mr', 'Daniel James', 'Turner', DATE '1986-04-17', 'AB123456C',
     '34 Willow Road', 'Edgbaston', 'Birmingham', 'B15 2QP', 930021, 'daniel.turner@example.com',
     '07700 900123', false, 'Respondent', TIMESTAMP '2026-11-01 09:00:00'),
    (930012, false, 'Ms', 'Rebecca Louise', 'Bennett', DATE '1989-08-21', NULL,
     '12 Orchard Close', NULL, 'Worcester', 'WR1 2AB', 930021, 'rebecca.bennett@example.com',
     '07700 900456', false, 'Respondent', TIMESTAMP '2026-11-01 09:00:00');
INSERT INTO public.respondent_accounts
    (respondent_account_id, business_unit_id, debtor_detail_id, third_party_contact_id, account_number, application_id,
     account_balance, orders_balance, orders_amount, payment_period, total_arrears, account_status,
     last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
     credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement, version_number)
VALUES
    (930001, 31003, 930301, 930401, 'TEST-P11786-1', 31003, 123.45, 0, 0, 'Monthly', 0, 'L',
     TIMESTAMP '2026-11-01 09:00:00', TIMESTAMP '2026-11-01 09:00:00', false, 0, 0,
     'REMO In', false, 'None', 'Court', 7),
    (930002, 31003, NULL, NULL, 'TEST-P11786-2', 31003, 45.67, 0, 0, 'Monthly', 0, 'L',
     TIMESTAMP '2026-11-01 09:00:00', TIMESTAMP '2026-11-01 09:00:00', false, 0, 0,
     'REMO In', false, 'None', 'Court', 1);
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (930101, 930001, 930011, 'Respondent'), (930102, 930002, 930012, 'Respondent');
INSERT INTO public.aliases (alias_id, party_id, sequence_number, forenames, surname)
VALUES (930501, 930011, 1, 'Daniel James', 'Taylor');

SELECT plan(13);

-- -----------------------------------------------------------------------------
-- Scenario: A provider captures exactly one current account in its session.
-- Setup: Two distinct synthetic accounts; audit fixture is explicitly installed.
-- Expected: The public procedure exists and creates only a temporary before-image.
-- -----------------------------------------------------------------------------
SELECT ok(to_regprocedure('public.p_audit_initialise(bigint,public.t_associated_record_type_enum)') IS NOT NULL,
    'initialise provider exists');
SELECT to_regprocedure('public.p_audit_initialise(bigint,public.t_associated_record_type_enum)') IS NOT NULL
    AS provider_available \gset
\if :provider_available
UPDATE public.respondent_accounts SET account_comment='Please quote the case reference.',
    remo_reference='FR/2026/00482',ca_reference='CA/2026/01842' WHERE respondent_account_id=930001;
SELECT lives_ok($$CALL public.p_audit_initialise(930001, 'respondent_accounts')$$, 'capture first account');
SELECT results_eq($$SELECT casefile_type::text,account_comment,remo_reference::text,ca_reference::text
    FROM temp_respondent_account_amendment_list$$,
    $$VALUES ('REMO In'::text,'Please quote the case reference.'::text,'FR/2026/00482'::text,'CA/2026/01842'::text)$$,
    'before-image includes all root case-information fields');
SELECT is((SELECT count(*)::integer FROM temp_respondent_account_amendment_list), 1, 'one before-image');
SELECT is((SELECT respondent_account_id FROM temp_respondent_account_amendment_list), 930001::bigint,
    'before-image is scoped to the selected account');
SELECT ok((SELECT relpersistence = 't' AND relnamespace = pg_my_temp_schema()
    FROM pg_class WHERE oid = 'temp_respondent_account_amendment_list'::regclass),
    'snapshot belongs to this temporary session namespace');
SELECT is((SELECT party_surname FROM temp_respondent_account_amendment_list), 'Turner',
    'captures current party value');

-- -----------------------------------------------------------------------------
-- Scenario: Reinitialisation replaces old state, including a different account.
-- Setup: Change the source, capture again, then capture the other account.
-- Expected: Old values and the previous account do not leak into the new snapshot.
-- -----------------------------------------------------------------------------
UPDATE public.parties SET surname = 'Morgan' WHERE party_id = 930011;
SELECT lives_ok($$CALL public.p_audit_initialise(930001, 'respondent_accounts')$$, 'replace same-account snapshot');
SELECT is((SELECT party_surname FROM temp_respondent_account_amendment_list), 'Morgan', 'replaced value is current');
CALL public.p_audit_initialise(930002, 'respondent_accounts');
SELECT is((SELECT respondent_account_id FROM temp_respondent_account_amendment_list), 930002::bigint,
    'a reused session captures only the second account');

-- -----------------------------------------------------------------------------
-- Scenario: Invalid captures fail and a caller rollback restores prior state.
-- Setup: Missing/null account requests, followed by a savepoint-scoped capture.
-- Expected: Errors propagate and the procedure does not commit the caller unit.
-- -----------------------------------------------------------------------------
SELECT throws_ok($$CALL public.p_audit_initialise(939999, 'respondent_accounts')$$, 'P0001', NULL,
    'missing account fails');
SELECT throws_ok($$CALL public.p_audit_initialise(NULL, 'respondent_accounts')$$, 'P0001', NULL,
    'missing input fails');
SAVEPOINT before_capture;
CALL public.p_audit_initialise(930001, 'respondent_accounts');
ROLLBACK TO SAVEPOINT before_capture;
SELECT is((SELECT respondent_account_id FROM temp_respondent_account_amendment_list), 930002::bigint,
    'caller rollback restores previous snapshot without internal commit');
\else
SELECT * FROM skip('provider absent before implementation', 12);
\endif
SELECT * FROM finish();
ROLLBACK;
