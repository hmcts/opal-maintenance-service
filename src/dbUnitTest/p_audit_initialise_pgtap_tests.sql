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
 * 14/12/2026  tonymort  PO-11792  Cover creditor snapshot scope and replacement.
 */

\set ON_ERROR_STOP 1
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';
SET LOCAL statement_timeout = '30s';
-- The actual routines must be committed before independent snapshot workers can call them.
-- Capture existing catalogue/column state so this owning suite can restore its setup.
SELECT EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='parties'
    AND column_name='main_telephone_number') AS had_main_telephone,
    EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema='public' AND table_name='parties'
    AND column_name='other_telephone_number') AS had_other_telephone \gset
CREATE TEMPORARY TABLE audit_catalogue_before ON COMMIT PRESERVE ROWS AS
    SELECT field_code FROM public.amendment_fields;
DO $gate$
BEGIN
    IF current_database()<>'opal_maintenance_db_unit_test' OR current_user<>'postgres'
        OR to_regclass('public.amendments') IS NOT NULL THEN
        RAISE EXCEPTION 'Audit snapshot coordination requires an empty harness-owned provider';
    END IF;
END;
$gate$;
CREATE EXTENSION IF NOT EXISTS dblink WITH SCHEMA public;
ALTER TABLE public.parties
    ADD COLUMN IF NOT EXISTS main_telephone_number VARCHAR(35),
    ADD COLUMN IF NOT EXISTS other_telephone_number VARCHAR(35);
\ir respondent_account_audit_fixture.sql
COMMIT;
BEGIN;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';
SET LOCAL statement_timeout = '30s';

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

SELECT plan(27);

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

-- -----------------------------------------------------------------------------
-- Scenario: Creditor snapshots retain one account and are replaced within the session.
-- Setup: Two separate Minor Creditors with distinct names and banking values.
-- Expected: Requested values only, explicit replacement and caller-controlled rollback.
-- -----------------------------------------------------------------------------
INSERT INTO public.parties
    (party_id,organisation,title,forenames,surname,address_line_1,country_id,restrict_personal_information,account_type)
VALUES (957101,false,'Ms','Sarah Louise','Bennett','24 Willow Road',930021,false,'Minor Creditor'),
       (957102,false,'Mr','Thomas James','Hughes','18 Market Street',930021,false,'Minor Creditor');
INSERT INTO public.creditor_accounts
    (creditor_account_id,business_unit_id,account_number,creditor_account_type,minor_creditor_party_id,
     from_suspense,hold_payout,pay_by_bacs,bank_sort_code,version_number)
VALUES (957001,31003,'TEST-P11792-1','MN',957101,false,false,true,'112233',7),
       (957002,31003,'TEST-P11792-2','MN',957102,false,false,true,'445566',4);
SELECT lives_ok($$CALL public.p_audit_initialise(957001,'creditor_accounts')$$,'capture creditor before-image');
SELECT is((SELECT count(*) FROM pg_temp.temp_creditor_account_amendment_list),1::bigint,
    'creditor snapshot contains one row');
SELECT is((SELECT creditor_account_id FROM pg_temp.temp_creditor_account_amendment_list),957001::bigint,
    'creditor snapshot targets the requested account');
SELECT is((SELECT bank_sort_code::text FROM pg_temp.temp_creditor_account_amendment_list),'112233',
    'creditor snapshot retains the selected account banking');
SAVEPOINT creditor_capture;
CALL public.p_audit_initialise(957002,'creditor_accounts');
SELECT is((SELECT creditor_account_id FROM pg_temp.temp_creditor_account_amendment_list),957002::bigint,
    'reinitialisation replaces the previous creditor snapshot');
ROLLBACK TO SAVEPOINT creditor_capture;
SELECT is((SELECT creditor_account_id FROM pg_temp.temp_creditor_account_amendment_list),957001::bigint,
    'caller rollback restores the earlier creditor snapshot');
CALL public.p_audit_initialise(957002,'creditor_accounts');
SELECT is((SELECT party_surname::text FROM pg_temp.temp_creditor_account_amendment_list),'Hughes',
    'session reuse captures the second Party rather than a previous value');
SELECT throws_ok($$CALL public.p_audit_initialise(957099,'creditor_accounts')$$,'P0001',NULL,
    'a missing creditor fails without successful capture');
SELECT throws_ok($$CALL public.p_audit_initialise(NULL,'creditor_accounts')$$,'P0001',NULL,
    'creditor initialisation requires an account identifier');

-- -----------------------------------------------------------------------------
-- Scenario: Two simultaneous transactions keep independent before-images.
-- Setup: Committed owned creditors and two bounded dblink connections call the real routine.
-- Expected: Distinct backends each retain exactly their own selected creditor snapshot.
-- -----------------------------------------------------------------------------
DO $workers$
DECLARE
    v_connection TEXT;
BEGIN
    IF COALESCE(dblink_get_connections(),ARRAY[]::TEXT[]) && ARRAY['audit792_setup','audit792_a','audit792_b'] THEN
        RAISE EXCEPTION 'Audit snapshot worker names already in use';
    END IF;
    v_connection := format('host=127.0.0.1 port=5432 dbname=%L user=postgres connect_timeout=5 options=%L',
        current_database(),'-csearch_path=pg_catalog,public -cstatement_timeout=10000 -clock_timeout=5000 -cidle_in_transaction_session_timeout=30000');
    PERFORM dblink_connect('audit792_setup',v_connection);
    PERFORM dblink_exec('audit792_setup',$seed$
        BEGIN;
        INSERT INTO public.countries (country_id,cjs_code,country_name,date_used_from,active)
        VALUES (957521,31792,'France',DATE '2000-01-01',true);
        INSERT INTO public.business_units
            (business_unit_id,business_unit_code,business_unit_name,business_unit_type,opal_domain,welsh_language)
        VALUES (31972,'Q792','Worcester snapshot test unit','Accounting Division','MAINTENANCE',false);
        INSERT INTO public.parties
            (party_id,organisation,forenames,surname,address_line_1,country_id,restrict_personal_information,account_type)
        VALUES (957601,false,'Alice','Harrison','18 Market Street',957521,false,'Minor Creditor'),
               (957602,false,'David','Hughes','26 Willow Road',957521,false,'Minor Creditor');
        INSERT INTO public.creditor_accounts
            (creditor_account_id,business_unit_id,account_number,creditor_account_type,minor_creditor_party_id,
             from_suspense,hold_payout,pay_by_bacs,version_number)
        VALUES (957501,31972,'SNAP-P11792-1','MN',957601,false,false,false,1),
               (957502,31972,'SNAP-P11792-2','MN',957602,false,false,false,1);
        COMMIT;
    $seed$);
    PERFORM dblink_connect('audit792_a',v_connection);
    PERFORM dblink_connect('audit792_b',v_connection);
    PERFORM dblink_exec('audit792_a','BEGIN');
    PERFORM dblink_exec('audit792_b','BEGIN');
    PERFORM dblink_exec('audit792_a',$call$CALL public.p_audit_initialise(957501,'creditor_accounts')$call$);
    PERFORM dblink_exec('audit792_b',$call$CALL public.p_audit_initialise(957502,'creditor_accounts')$call$);
END;
$workers$;
SELECT is((SELECT account_id FROM dblink('audit792_a',
    'SELECT creditor_account_id FROM pg_temp.temp_creditor_account_amendment_list') AS x(account_id BIGINT)),
    957501::bigint,'first open transaction retains only its first creditor');
SELECT is((SELECT account_id FROM dblink('audit792_b',
    'SELECT creditor_account_id FROM pg_temp.temp_creditor_account_amendment_list') AS x(account_id BIGINT)),
    957502::bigint,'second open transaction retains only its second creditor');
SELECT is((SELECT n FROM dblink('audit792_a',
    'SELECT count(*) FROM pg_temp.temp_creditor_account_amendment_list') AS x(n BIGINT)),
    1::bigint,'first worker snapshot has exactly one account');
SELECT is((SELECT n FROM dblink('audit792_b',
    'SELECT count(*) FROM pg_temp.temp_creditor_account_amendment_list') AS x(n BIGINT)),
    1::bigint,'second worker snapshot has exactly one account');
SELECT isnt((SELECT pid FROM dblink('audit792_a','SELECT pg_backend_pid()') AS x(pid INTEGER)),
    (SELECT pid FROM dblink('audit792_b','SELECT pg_backend_pid()') AS x(pid INTEGER)),
    'snapshots were observed on independent PostgreSQL sessions');
DO $cleanup_workers$
BEGIN
    PERFORM dblink_exec('audit792_a','ROLLBACK');
    PERFORM dblink_exec('audit792_b','ROLLBACK');
    PERFORM dblink_disconnect('audit792_a');
    PERFORM dblink_disconnect('audit792_b');
    PERFORM dblink_exec('audit792_setup',$cleanup$
        BEGIN;
        DELETE FROM public.creditor_accounts WHERE creditor_account_id IN (957501,957502);
        DELETE FROM public.parties WHERE party_id IN (957601,957602);
        DELETE FROM public.business_units WHERE business_unit_id=31972;
        DELETE FROM public.countries WHERE country_id=957521;
        COMMIT;
    $cleanup$);
    PERFORM dblink_disconnect('audit792_setup');
    IF COALESCE(dblink_get_connections(),ARRAY[]::TEXT[]) && ARRAY['audit792_setup','audit792_a','audit792_b'] THEN
        RAISE EXCEPTION 'Audit snapshot workers were not disconnected';
    END IF;
    IF EXISTS(SELECT 1 FROM public.creditor_accounts WHERE creditor_account_id IN (957501,957502))
        OR EXISTS(SELECT 1 FROM public.parties WHERE party_id IN (957601,957602)) THEN
        RAISE EXCEPTION 'Audit snapshot worker fixture was not removed';
    END IF;
END;
$cleanup_workers$;
\else
SELECT * FROM skip('provider absent before implementation', 26);
\endif
SELECT * FROM finish();
ROLLBACK;

-- Restore only the provider and columns this disposable-only suite installed.
BEGIN;
DO $provider_cleanup$
BEGIN
    IF NOT EXISTS(SELECT 1 FROM account_details_contract_fixture.audit_provider
        WHERE provider_key='PO-11786-respondent-audit' AND provider_version=3) THEN
        RAISE EXCEPTION 'Audit fixture ownership changed before cleanup';
    END IF;
END;
$provider_cleanup$;
DROP PROCEDURE public.p_audit_initialise(BIGINT,public.t_associated_record_type_enum);
DROP PROCEDURE public.p_audit_finalise(BIGINT,public.t_associated_record_type_enum,SMALLINT,VARCHAR,VARCHAR);
DROP VIEW public.v_audit_creditor_accounts;
DROP VIEW public.v_audit_respondent_accounts;
DROP TABLE public.amendments;
DROP SCHEMA account_details_contract_fixture CASCADE;
DELETE FROM public.amendment_fields WHERE field_code BETWEEN 1 AND 58
    AND NOT EXISTS(SELECT 1 FROM pg_temp.audit_catalogue_before b WHERE b.field_code=amendment_fields.field_code);
\if :had_main_telephone
\else
ALTER TABLE public.parties DROP COLUMN main_telephone_number;
\endif
\if :had_other_telephone
\else
ALTER TABLE public.parties DROP COLUMN other_telephone_number;
\endif
DROP TABLE pg_temp.audit_catalogue_before;
COMMIT;
