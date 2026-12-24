/**
 * OPAL Program
 *
 * MODULE      : p_audit_initialise_pgtap_tests.sql
 *
 * DESCRIPTION : Verify session-local account before-images and error propagation.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 22/12/2026  Chris Larkin  PO-11799      Verify audit initialisation.
 */

-- OPAL-DB-UPGRADE {"id":"p_audit_initialise.create","candidate":"ddl/V1_94__create_p_audit_initialise.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"routine","identity":"public.p_audit_initialise(bigint,public.t_associated_record_type_enum)"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"audit_initialise.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
CREATE EXTENSION IF NOT EXISTS dblink WITH SCHEMA public;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';
SET LOCAL client_min_messages = NOTICE;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '90s';
SELECT plan(27);

-- -----------------------------------------------------------------------------
-- Scenario: Resolve the exact callable contract.
-- Setup: Inspect the two-argument identity in the application schema.
-- Expected: The procedure has two required IN parameters, no output and invoker rights.
-- -----------------------------------------------------------------------------
SELECT ok(EXISTS (
    SELECT 1
      FROM pg_proc
     WHERE oid = TO_REGPROCEDURE('public.p_audit_initialise(bigint,public.t_associated_record_type_enum)')
       AND prokind = 'p'
       AND proargnames = ARRAY['pi_associated_account_id', 'pi_record_type']
       AND proargmodes IS NULL
       AND pronargdefaults = 0
       AND prorettype = 'void'::REGTYPE
       AND NOT proretset
       AND NOT prosecdef
), 'Initialise has the agreed IN-only procedure signature');

-- -----------------------------------------------------------------------------
-- Scenario: Prepare two distinct accounts per route.
-- Setup: Each session inserts its own synthetic fixtures with explicit keys.
-- Expected: Both projections can distinguish their selected account from another.
-- -----------------------------------------------------------------------------
-- Return the same seed statements for local and isolated remote transactions.
CREATE FUNCTION pg_temp.creditor_fixture(unit_id INTEGER)
RETURNS TEXT LANGUAGE sql AS $sql$
    SELECT FORMAT($seed$
INSERT INTO public.countries (
    country_id,
    cjs_code,
    country_name,
    date_used_from,
    active
) VALUES (
    -%1$s,
    %1$s,
    'Fixture country %1$s',
    DATE '2026-01-01',
    TRUE
);

INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    welsh_language
) VALUES (
    %1$s,
    'I%2$s',
    'Fixture BU %1$s',
    'Area',
    FALSE
);

INSERT INTO public.parties (
    party_id,
    organisation,
    surname,
    address_line_1,
    country_id,
    restrict_personal_information,
    account_type
) VALUES (
    -%1$s,
    FALSE,
    'Fixture %1$s',
    'Synthetic',
    -%1$s,
    FALSE,
    'Minor Creditor'
);

INSERT INTO public.creditor_accounts (
    creditor_account_id,
    business_unit_id,
    account_number,
    creditor_account_type,
    minor_creditor_party_id,
    from_suspense,
    hold_payout,
    pay_by_bacs,
    non_uk_bank_detail
) VALUES (
    -%1$s,
    %1$s,
    'C%1$s',
    'MN',
    -%1$s,
    FALSE,
    FALSE,
    FALSE,
    '{"account_name" : "Fixture %1$s", "bank_name" : null}'::JSON
);
$seed$, unit_id, unit_id % 1000);
$sql$;

DO $fixtures$
BEGIN
    EXECUTE pg_temp.creditor_fixture(31799);
    EXECUTE pg_temp.creditor_fixture(31798);
END;
$fixtures$;

INSERT INTO public.maintenance_applications (
    application_id,
    application_code,
    application_title,
    application_group,
    active,
    date_used_from
) VALUES (
    31799,
    'IA799',
    'Audit fixture',
    'Synthetic',
    TRUE,
    DATE '2026-01-01'
);

INSERT INTO public.parties (
    party_id,
    organisation,
    surname,
    address_line_1,
    country_id,
    restrict_personal_information,
    account_type
) VALUES (
    -1179901,
    FALSE,
    'Respondent A',
    'Synthetic',
    -31799,
    FALSE,
    'Respondent'
), (
    -1179902,
    FALSE,
    'Respondent B',
    'Synthetic',
    -31799,
    FALSE,
    'Respondent'
);

INSERT INTO public.aliases (
    alias_id,
    party_id,
    sequence_number,
    forenames,
    surname
) VALUES (
    -1179901,
    -1179901,
    1,
    'Alias one',
    'Fixture'
);

INSERT INTO public.respondent_accounts (
    respondent_account_id,
    business_unit_id,
    account_number,
    application_id,
    account_balance,
    orders_balance,
    orders_amount,
    payment_period,
    total_arrears,
    account_status,
    last_movement_date,
    date_arrears_last_updated,
    allow_cheques,
    cheque_clearance_period,
    credit_trans_clearance_period,
    casefile_type,
    interest_flag,
    indexation,
    payment_arrangement,
    version_number,
    account_comment
) VALUES (
    -1179901,
    31799,
    'R799A',
    31799,
    0,
    0,
    0,
    'Weekly',
    0,
    'L',
    DATE '2026-01-01',
    DATE '2026-01-01',
    FALSE,
    0,
    0,
    'REMO In',
    FALSE,
    'None',
    'Court',
    1,
    'Before A'
), (
    -1179902,
    31799,
    'R799B',
    31799,
    0,
    0,
    0,
    'Weekly',
    0,
    'L',
    DATE '2026-01-01',
    DATE '2026-01-01',
    FALSE,
    0,
    0,
    NULL,
    FALSE,
    'None',
    'Court',
    1,
    'Before B'
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    associated_account_id,
    association_type
) VALUES (
    -1179901,
    -1179901,
    -1179901,
    'Respondent'
), (
    -1179902,
    -1179902,
    -1179902,
    'Respondent'
);

-- -----------------------------------------------------------------------------
-- Scenario: Reject invalid inputs before creating a snapshot.
-- Setup: Capture exception fields in a test subtransaction and enable client notices.
-- Expected: The ID takes precedence. Invalid enum text fails while binding the call.
-- -----------------------------------------------------------------------------
CREATE FUNCTION pg_temp.failure_fields(
    account_id BIGINT,
    record_type TEXT,
    direct_drop BOOLEAN DEFAULT FALSE
) RETURNS JSONB LANGUAGE plpgsql AS $test$
DECLARE
    v_state TEXT;
    v_message TEXT;
    v_detail TEXT;
    v_hint TEXT;

BEGIN
    IF direct_drop THEN
        DROP TABLE pg_temp.temp_creditor_account_amendment_list;
    ELSE
        CALL public.p_audit_initialise(account_id, record_type::public.t_associated_record_type_enum);
    END IF;

    RETURN NULL;

EXCEPTION
    WHEN OTHERS THEN
        GET STACKED DIAGNOSTICS
            v_state = RETURNED_SQLSTATE,
            v_message = MESSAGE_TEXT,
            v_detail = PG_EXCEPTION_DETAIL,
            v_hint = PG_EXCEPTION_HINT;

        RETURN JSONB_BUILD_ARRAY(v_state, v_message, v_detail, v_hint);
END;
$test$;

SELECT is(
    pg_temp.failure_fields(NULL, NULL),
    JSONB_BUILD_ARRAY('P2001',
        'public.p_audit_initialise: Cannot capture audit snapshot. Associated account ID cannot be null.',
        '', ''),
    'Null ID wins when both inputs are null'
);

SELECT is(
    pg_temp.failure_fields(NULL, 'respondent_accounts'),
    JSONB_BUILD_ARRAY('P2001',
        'public.p_audit_initialise: Cannot capture audit snapshot. Associated account ID cannot be null.',
        '', ''),
    'A null ID fails for a supported type'
);

SELECT is(
    pg_temp.failure_fields(-1179901, NULL),
    JSONB_BUILD_ARRAY('P2002',
        'public.p_audit_initialise: Cannot capture audit snapshot. Invalid record type. Must be respondent_accounts or creditor_accounts.',
        'pi_record_type = <NULL>', ''),
    'Null type is identified explicitly'
);

SELECT is(
    pg_temp.failure_fields(-1179901, 'creditor_transactions'),
    JSONB_BUILD_ARRAY('P2002',
        'public.p_audit_initialise: Cannot capture audit snapshot. Invalid record type. Must be respondent_accounts or creditor_accounts.',
        'pi_record_type = creditor_transactions', ''),
    'Creditor transactions are unsupported'
);

SELECT is(
    pg_temp.failure_fields(-1179901, 'suspense_transactions'),
    JSONB_BUILD_ARRAY('P2002',
        'public.p_audit_initialise: Cannot capture audit snapshot. Invalid record type. Must be respondent_accounts or creditor_accounts.',
        'pi_record_type = suspense_transactions', ''),
    'Suspense transactions are unsupported'
);

SELECT is(
    pg_temp.failure_fields(-1179901, 'synthetic_invalid_type') ->> 0,
    '22P02',
    'Invalid enum text retains the native binding error'
);

SELECT ok(
    TO_REGCLASS('pg_temp.temp_respondent_account_amendment_list') IS NULL
    AND TO_REGCLASS('pg_temp.temp_creditor_account_amendment_list') IS NULL,
    'Invalid inputs leave the session without a snapshot'
);

-- -----------------------------------------------------------------------------
-- Scenario: Capture the requested Respondent before mutation.
-- Setup: Select the first Respondent with another account available.
-- Expected: One complete temporary row matches the TDIA and preserves its original values.
-- -----------------------------------------------------------------------------
CALL public.p_audit_initialise(-1179901, 'respondent_accounts');

SELECT ok(EXISTS (
    SELECT 1
      FROM pg_class
     WHERE oid = 'pg_temp.temp_respondent_account_amendment_list'::REGCLASS
       AND relnamespace = PG_MY_TEMP_SCHEMA()
       AND relkind = 'r'
       AND relpersistence = 't'
), 'Respondent snapshot belongs to this temporary schema');

SELECT is(
    (SELECT ARRAY_AGG(attname::TEXT || ' ' || FORMAT_TYPE(atttypid, atttypmod) ORDER BY attnum)
       FROM pg_attribute
      WHERE attrelid = 'pg_temp.temp_respondent_account_amendment_list'::REGCLASS
        AND attnum > 0
        AND NOT attisdropped),
    ARRAY[
        'respondent_account_id bigint',
        'casefile_type t_casefile_type_enum',
        'account_comment text',
        'remo_reference character varying(20)',
        'ca_reference character varying(50)',
        'central_authority_id bigint',
        'party_party_id bigint',
        'party_surname character varying(50)',
        'party_forenames character varying(50)',
        'party_title character varying(20)',
        'party_birth_date date',
        'party_national_insurance_number character varying(10)',
        'party_address_line_1 character varying(35)',
        'party_address_line_2 character varying(35)',
        'party_address_line_3 character varying(35)',
        'party_address_line_4 character varying(35)',
        'party_address_line_5 character varying(35)',
        'party_postcode character varying(10)',
        'party_country_id bigint',
        'party_email_1 character varying(80)',
        'party_email_2 character varying(80)',
        'party_restrict_personal_information boolean',
        'party_main_telephone_number character varying(35)',
        'party_other_telephone_number character varying(35)',
        'alias_1_alias_id bigint',
        'alias_1_forenames character varying(50)',
        'alias_1_surname character varying(50)',
        'alias_2_alias_id bigint',
        'alias_2_forenames character varying(50)',
        'alias_2_surname character varying(50)',
        'alias_3_alias_id bigint',
        'alias_3_forenames character varying(50)',
        'alias_3_surname character varying(50)',
        'alias_4_alias_id bigint',
        'alias_4_forenames character varying(50)',
        'alias_4_surname character varying(50)',
        'alias_5_alias_id bigint',
        'alias_5_forenames character varying(50)',
        'alias_5_surname character varying(50)',
        'debtor_detail_id bigint',
        'employer_name character varying(50)',
        'employer_address_line_1 character varying(35)',
        'employer_address_line_2 character varying(35)',
        'employer_address_line_3 character varying(35)',
        'employer_address_line_4 character varying(35)',
        'employer_address_line_5 character varying(35)',
        'employer_postcode character varying(10)',
        'employer_country_id bigint',
        'employee_reference character varying(35)',
        'employer_telephone character varying(35)',
        'employer_email character varying(80)',
        'third_party_third_party_contact_id bigint',
        'third_party_name_organisation character varying(40)',
        'third_party_relationship character varying(40)',
        'third_party_reference character varying(40)',
        'third_party_address_line_1 character varying(35)',
        'third_party_address_line_2 character varying(35)',
        'third_party_address_line_3 character varying(35)',
        'third_party_address_line_4 character varying(35)',
        'third_party_address_line_5 character varying(35)',
        'third_party_postcode character varying(10)',
        'third_party_country bigint'
    ]::TEXT[],
    'Respondent snapshot has all 62 columns in order with exact types'
);

SELECT is(
    (SELECT ROW_TO_JSON(s)::TEXT FROM pg_temp.temp_respondent_account_amendment_list s),
    (SELECT ROW_TO_JSON(v)::TEXT FROM public.v_audit_respondent_accounts v
      WHERE respondent_account_id = -1179901),
    'Respondent snapshot matches every view value'
);

SELECT ok(
    (SELECT COUNT(*) = 1 AND BOOL_AND(respondent_account_id = -1179901
        AND account_comment IS NOT DISTINCT FROM 'Before A'
        AND alias_1_forenames IS NOT DISTINCT FROM 'Alias one'
        AND alias_2_alias_id IS NULL
        AND employer_name IS NULL)
       FROM pg_temp.temp_respondent_account_amendment_list),
    'Respondent capture is scoped and preserves the first alias and optional nulls'
);

UPDATE public.respondent_accounts SET account_comment = 'After R' WHERE respondent_account_id = -1179901;

SELECT ok(
    (SELECT account_comment FROM public.v_audit_respondent_accounts WHERE respondent_account_id = -1179901) = 'After R'
    AND (SELECT account_comment FROM pg_temp.temp_respondent_account_amendment_list) = 'Before A',
    'Respondent snapshot stays frozen when the caller changes the source'
);

-- -----------------------------------------------------------------------------
-- Scenario: Capture the requested Creditor before mutation.
-- Setup: Select the first Creditor with another account available.
-- Expected: One complete temporary row matches the TDIA and preserves its original values.
-- -----------------------------------------------------------------------------
CALL public.p_audit_initialise(-31799, 'creditor_accounts');

SELECT ok(EXISTS (
    SELECT 1
      FROM pg_class
     WHERE oid = 'pg_temp.temp_creditor_account_amendment_list'::REGCLASS
       AND relnamespace = PG_MY_TEMP_SCHEMA()
       AND relkind = 'r'
       AND relpersistence = 't'
), 'Creditor snapshot belongs to this temporary schema');

SELECT is(
    (SELECT ARRAY_AGG(attname::TEXT || ' ' || FORMAT_TYPE(atttypid, atttypmod) ORDER BY attnum)
       FROM pg_attribute
      WHERE attrelid = 'pg_temp.temp_creditor_account_amendment_list'::REGCLASS
        AND attnum > 0
        AND NOT attisdropped),
    ARRAY[
        'creditor_account_id bigint',
        'bank_sort_code character varying(6)',
        'bank_account_number character varying(10)',
        'bank_account_name character varying(18)',
        'bank_account_reference character varying(18)',
        'non_uk_bank_detail json',
        'party_party_id bigint',
        'party_organisation_name character varying(80)',
        'party_foreign_authority_reference text',
        'party_surname character varying(50)',
        'party_forenames character varying(50)',
        'party_title character varying(20)',
        'party_birth_date date',
        'party_address_line_1 character varying(35)',
        'party_address_line_2 character varying(35)',
        'party_address_line_3 character varying(35)',
        'party_address_line_4 character varying(35)',
        'party_address_line_5 character varying(35)',
        'party_postcode character varying(10)',
        'party_country_id bigint',
        'party_email_1 character varying(80)',
        'party_email_2 character varying(80)',
        'party_restrict_personal_information boolean',
        'party_main_telephone_number character varying(35)',
        'party_other_telephone_number character varying(35)',
        'alias_1_alias_id bigint',
        'alias_1_forenames character varying(50)',
        'alias_1_surname character varying(50)',
        'alias_2_alias_id bigint',
        'alias_2_forenames character varying(50)',
        'alias_2_surname character varying(50)',
        'alias_3_alias_id bigint',
        'alias_3_forenames character varying(50)',
        'alias_3_surname character varying(50)',
        'alias_4_alias_id bigint',
        'alias_4_forenames character varying(50)',
        'alias_4_surname character varying(50)',
        'alias_5_alias_id bigint',
        'alias_5_forenames character varying(50)',
        'alias_5_surname character varying(50)',
        'third_party_third_party_contact_id bigint',
        'third_party_name_organisation character varying(40)',
        'third_party_relationship character varying(40)',
        'third_party_reference character varying(40)',
        'third_party_address_line_1 character varying(35)',
        'third_party_address_line_2 character varying(35)',
        'third_party_address_line_3 character varying(35)',
        'third_party_address_line_4 character varying(35)',
        'third_party_address_line_5 character varying(35)',
        'third_party_postcode character varying(10)',
        'third_party_country bigint'
    ]::TEXT[],
    'Creditor snapshot has all 51 columns in order with exact types'
);

SELECT is(
    (SELECT ROW_TO_JSON(s)::TEXT FROM pg_temp.temp_creditor_account_amendment_list s),
    (SELECT ROW_TO_JSON(v)::TEXT FROM public.v_audit_creditor_accounts v
      WHERE creditor_account_id = -31799),
    'Creditor snapshot matches every view value'
);

SELECT ok(
    (SELECT COUNT(*) = 1 AND BOOL_AND(creditor_account_id = -31799
        AND party_surname IS NOT DISTINCT FROM 'Fixture 31799'
        AND bank_sort_code IS NULL
        AND non_uk_bank_detail::TEXT IS NOT DISTINCT FROM '{"account_name" : "Fixture 31799", "bank_name" : null}')
       FROM pg_temp.temp_creditor_account_amendment_list),
    'Creditor capture is scoped and preserves raw bank JSON and nulls'
);

UPDATE public.parties SET surname = 'After C' WHERE party_id = -31799;

SELECT ok(
    (SELECT party_surname FROM public.v_audit_creditor_accounts WHERE creditor_account_id = -31799) = 'After C'
    AND (SELECT party_surname FROM pg_temp.temp_creditor_account_amendment_list) = 'Fixture 31799',
    'Creditor snapshot stays frozen when the caller changes the source'
);

-- -----------------------------------------------------------------------------
-- Scenario: Reject absent accounts with existing snapshots.
-- Setup: Select missing IDs after both real captures. Catch each error at a savepoint.
-- Expected: The failed replacements restore both originals and propagate exact diagnostics.
-- -----------------------------------------------------------------------------
SELECT is(
    pg_temp.failure_fields(-1179999, 'respondent_accounts'),
    JSONB_BUILD_ARRAY('P2003',
        'public.p_audit_initialise: Cannot capture audit snapshot. No respondent account found for the supplied ID.',
        'pi_associated_account_id = -1179999', ''),
    'Missing Respondent returns the lookup ID'
);

SELECT is(
    pg_temp.failure_fields(-31795, 'creditor_accounts'),
    JSONB_BUILD_ARRAY('P2004',
        'public.p_audit_initialise: Cannot capture audit snapshot. No creditor account found for the supplied ID.',
        'pi_associated_account_id = -31795', ''),
    'Missing Creditor returns the lookup ID'
);

SELECT ok(
    (SELECT account_comment FROM pg_temp.temp_respondent_account_amendment_list) = 'Before A'
    AND (SELECT party_surname FROM pg_temp.temp_creditor_account_amendment_list) = 'Fixture 31799',
    'A failed replacement restores each original before-image'
);

-- -----------------------------------------------------------------------------
-- Scenario: Propagate a native failure inside the procedure.
-- Setup: A dependent temporary view prevents DROP TABLE. Compare with the direct failure.
-- Expected: The native code, message, synthetic detail marker and hint survive.
-- -----------------------------------------------------------------------------
CREATE TEMP VIEW synthetic_marker_11799 AS
    SELECT creditor_account_id FROM pg_temp.temp_creditor_account_amendment_list;

CREATE TEMP TABLE observed_failure AS
    SELECT pg_temp.failure_fields(-31798, 'creditor_accounts') AS fields;

SELECT ok(
    (SELECT fields ->> 0 = '2BP01'
        AND STRPOS(fields ->> 2, 'synthetic_marker_11799') > 0
        AND fields = pg_temp.failure_fields(NULL, NULL, TRUE)
       FROM pg_temp.observed_failure),
    'Native dependency error and all original diagnostic fields reach the caller'
);

DROP VIEW pg_temp.synthetic_marker_11799;

-- -----------------------------------------------------------------------------
-- Scenario: Replace the selected snapshot and reverse the replacement.
-- Setup: Reuse this connection for a second Respondent inside a caller savepoint.
-- Expected: Rollback restores the first row. A new call must replace it again.
-- -----------------------------------------------------------------------------
SAVEPOINT before_replacement;
CALL public.p_audit_initialise(-1179902, 'respondent_accounts');
DO $check$
BEGIN
    IF (SELECT respondent_account_id FROM pg_temp.temp_respondent_account_amendment_list)
        IS DISTINCT FROM -1179902 THEN
        RAISE EXCEPTION 'Expected the second Respondent before rollback';
    END IF;
END;
$check$;
ROLLBACK TO SAVEPOINT before_replacement;
RELEASE SAVEPOINT before_replacement;

SELECT is(
    (SELECT account_comment FROM pg_temp.temp_respondent_account_amendment_list),
    'Before A',
    'Caller rollback restores the original snapshot'
);

CALL public.p_audit_initialise(-1179902, 'respondent_accounts');

SELECT ok(
    (SELECT respondent_account_id = -1179902 AND account_comment = 'Before B' AND casefile_type IS NULL
       FROM pg_temp.temp_respondent_account_amendment_list)
    AND (SELECT party_surname FROM pg_temp.temp_creditor_account_amendment_list) = 'Fixture 31799',
    'A reused connection replaces only the Respondent snapshot'
);

CALL public.p_audit_initialise(-31798, 'creditor_accounts');

SELECT ok(
    (SELECT creditor_account_id = -31798 AND party_surname = 'Fixture 31798'
       FROM pg_temp.temp_creditor_account_amendment_list)
    AND (SELECT respondent_account_id FROM pg_temp.temp_respondent_account_amendment_list) = -1179902,
    'Creditor replacement leaves the second Respondent in place'
);

SELECT ok(NOT EXISTS (
    SELECT 1 FROM pg_class
     WHERE relname IN ('temp_respondent_account_amendment_list', 'temp_creditor_account_amendment_list')
       AND relpersistence <> 't'
), 'Neither snapshot exists as a persistent relation');

-- -----------------------------------------------------------------------------
-- Scenario: Isolate two overlapping Creditor transactions.
-- Setup: Open both sessions and capture different accounts before reading either.
-- Expected: Both snapshots are private. Full rollback removes each table and its source fixtures.
-- -----------------------------------------------------------------------------
CREATE TEMP TABLE session_results (
    slot INTEGER PRIMARY KEY,
    backend_pid INTEGER NOT NULL,
    captured_count BIGINT NOT NULL,
    captured_id BIGINT,
    captured_surname TEXT,
    rolled_back BOOLEAN DEFAULT FALSE
);

DO $sessions$
DECLARE
    v_names CONSTANT TEXT[] := ARRAY['po11799_a', 'po11799_b'];
    v_units CONSTANT INTEGER[] := ARRAY[31797, 31796];
    v_connection TEXT;
    v_name TEXT;
    v_owned TEXT[] := ARRAY[]::TEXT[];

BEGIN
    IF COALESCE(public.DBLINK_GET_CONNECTIONS(), ARRAY[]::TEXT[]) && v_names THEN
        RAISE EXCEPTION 'Audit test connection name collision';
    END IF;

    v_connection := FORMAT(
        'host=127.0.0.1 port=5432 dbname=%L user=postgres connect_timeout=5 options=%L',
        CURRENT_DATABASE(),
        '-csearch_path=pg_catalog,public -cstatement_timeout=20000 -clock_timeout=5000 -cidle_in_transaction_session_timeout=30000');

    -- Keep both caller transactions open until the two reads and checks have finished.
    FOR i IN 1..2 LOOP
        PERFORM public.DBLINK_CONNECT(v_names[i], v_connection);
        v_owned := ARRAY_APPEND(v_owned, v_names[i]);
        PERFORM public.DBLINK_EXEC(v_names[i], 'BEGIN');
        PERFORM public.DBLINK_EXEC(v_names[i], pg_temp.creditor_fixture(v_units[i]));
        PERFORM public.DBLINK_EXEC(v_names[i],
            FORMAT('CALL public.p_audit_initialise(%s, ''creditor_accounts'')', -v_units[i]));
    END LOOP;

    FOR i IN 1..2 LOOP
        INSERT INTO pg_temp.session_results (
            slot,
            backend_pid,
            captured_count,
            captured_id,
            captured_surname
        )
        SELECT i, r.pid, r.n, r.account_id, r.surname
          FROM public.DBLINK(v_names[i], $read$
              SELECT PG_BACKEND_PID(), COUNT(*), MIN(creditor_account_id), MIN(party_surname)
                FROM pg_temp.temp_creditor_account_amendment_list
          $read$) AS r(pid INTEGER, n BIGINT, account_id BIGINT, surname TEXT);
    END LOOP;

    IF (SELECT COUNT(DISTINCT backend_pid) FROM pg_temp.session_results
         WHERE backend_pid <> PG_BACKEND_PID()
           AND captured_count = 1
           AND captured_id = -v_units[slot]
           AND captured_surname = 'Fixture ' || v_units[slot]::TEXT) <> 2 THEN
        RAISE EXCEPTION 'Concurrent snapshot isolation failed';
    END IF;

    -- Inspect the same backends again after caller rollback.
    FOR i IN 1..2 LOOP
        PERFORM public.DBLINK_EXEC(v_names[i], 'ROLLBACK');
        UPDATE pg_temp.session_results s
           SET rolled_back = r.pid = s.backend_pid AND r.absent
          FROM public.DBLINK(v_names[i], $verify$
              SELECT PG_BACKEND_PID(),
                     TO_REGCLASS('pg_temp.temp_creditor_account_amendment_list') IS NULL
                     AND NOT EXISTS (SELECT 1 FROM public.creditor_accounts WHERE creditor_account_id IN (-31797, -31796))
                     AND NOT EXISTS (SELECT 1 FROM public.parties WHERE party_id IN (-31797, -31796))
                     AND NOT EXISTS (SELECT 1 FROM public.business_units WHERE business_unit_id IN (31797, 31796))
                     AND NOT EXISTS (SELECT 1 FROM public.countries WHERE country_id IN (-31797, -31796))
          $verify$) AS r(pid INTEGER, absent BOOLEAN)
         WHERE s.slot = i;
        PERFORM public.DBLINK_DISCONNECT(v_names[i]);
    END LOOP;

EXCEPTION
    WHEN OTHERS THEN
        -- Disconnect also aborts an open transaction if explicit rollback fails.
        FOREACH v_name IN ARRAY v_owned LOOP
            IF v_name = ANY(COALESCE(public.DBLINK_GET_CONNECTIONS(), ARRAY[]::TEXT[])) THEN
                BEGIN
                    PERFORM public.DBLINK_EXEC(v_name, 'ROLLBACK', FALSE);
                EXCEPTION WHEN OTHERS THEN
                    RAISE WARNING 'Remote rollback failed for %', v_name;
                END;

                BEGIN
                    PERFORM public.DBLINK_DISCONNECT(v_name);
                EXCEPTION WHEN OTHERS THEN
                    RAISE WARNING 'Remote disconnect failed for %', v_name;
                END;
            END IF;
        END LOOP;

        RAISE;
END;
$sessions$;

SELECT ok(
    (SELECT COUNT(*) = 2 AND BOOL_AND(rolled_back IS TRUE) FROM pg_temp.session_results)
    AND NOT (COALESCE(public.DBLINK_GET_CONNECTIONS(), ARRAY[]::TEXT[])
             && ARRAY['po11799_a', 'po11799_b']),
    'Caller rollback removes fresh snapshots and fixtures before disconnection'
);

SELECT * FROM finish();
ROLLBACK;
