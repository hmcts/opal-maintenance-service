/**
 * OPAL Program
 *
 * MODULE      : v_major_creditor_account_header_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the Major Creditor account header and Awaiting payout.
 *
 * CHANGE HISTORY:
 *
 * Date        Author            Ticket        Nature of Change
 * ----------  ----------------  ------------  ----------------------------------------
 * 21/12/2026  Kamil Abdulsalam  PO-11813      Create the owning view test suite.
 * 22/12/2026  Kamil Abdulsalam  PO-11813      Verify view and column comments.
 */

-- OPAL-DB-UPGRADE {"id":"major_creditor_account_header.create","candidate":"ddl/V1_90__create_v_major_creditor_account_header.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_major_creditor_account_header"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"major_creditor_account_header.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';
SELECT plan(11);

-- -----------------------------------------------------------------------------
-- Scenario: The header is available to its reader.
-- Setup: Inspect the migrated database catalogue.
-- Expected: An ordinary view exists in public.
-- -----------------------------------------------------------------------------
SELECT has_view('public', 'v_major_creditor_account_header', 'Major Creditor header view exists');

-- -----------------------------------------------------------------------------
-- Scenario: Database readers can look up the purpose of the view and its columns.
-- Setup: Read the comments stored in the PostgreSQL catalogue.
-- Expected: The view and every projected column have a non-blank comment.
-- -----------------------------------------------------------------------------
SELECT ok(NULLIF(btrim(obj_description('public.v_major_creditor_account_header'::regclass, 'pg_class')), '') IS NOT NULL,
          'the header view has a comment');
SELECT is_empty(
    $$SELECT attname
        FROM pg_attribute
       WHERE attrelid = 'public.v_major_creditor_account_header'::regclass
         AND attnum > 0 AND NOT attisdropped
         AND NULLIF(btrim(col_description(attrelid, attnum)), '') IS NULL$$,
    'every header column has a comment');

-- -----------------------------------------------------------------------------
-- Scenario: The API can map the complete header projection.
-- Setup: Read the view columns in ordinal order.
-- Expected: Each column retains the approved name and PostgreSQL type.
-- -----------------------------------------------------------------------------
SELECT is(
    (SELECT array_agg(attname::text || ' ' || format_type(atttypid, atttypmod) ORDER BY attnum)
       FROM pg_attribute
      WHERE attrelid = 'public.v_major_creditor_account_header'::regclass
        AND attnum > 0 AND NOT attisdropped),
    ARRAY['creditor_account_id bigint', 'account_number character varying(20)',
          'creditor_account_type t_creditor_account_type_enum', 'major_creditor_id bigint',
          'major_creditor_name character varying(100)', 'business_unit_id smallint',
          'business_unit_name character varying(200)', 'version_number bigint',
          'hold_payout boolean', 'awaiting_payout numeric'],
    'column names, order and types match the header contract');

-- -----------------------------------------------------------------------------
-- Scenario: Only linked MJ accounts have a header, even before the first posting.
-- Setup: Two masters, five MJ accounts, MN and CF accounts and an unlinked MJ.
--        Master A is an inactive Central Authority in a different unit to account A.
-- Expected: Each linked MJ account has one row, using its own unit, version and hold.
-- -----------------------------------------------------------------------------
INSERT INTO public.business_units (business_unit_id, business_unit_code, business_unit_name,
                                   business_unit_type, welsh_language)
VALUES (-11813, 'H13A', 'Header unit A', 'Area', FALSE),
       (-11814, 'H13B', 'Header unit B', 'Area', FALSE);

INSERT INTO public.major_creditors (major_creditor_id, business_unit_id, major_creditor_code,
                                    name, address_line_1, active, central_authority)
VALUES (-118131, -11814, 'M13A', 'Header creditor A', 'Fixture A', FALSE, TRUE),
       (-118132, -11814, 'M13B', 'Header creditor B', 'Fixture B', TRUE, FALSE);

INSERT INTO public.creditor_accounts (creditor_account_id, business_unit_id, account_number,
                                      creditor_account_type, major_creditor_id, version_number,
                                      hold_payout, from_suspense, pay_by_bacs)
VALUES (-1181301, -11813, 'A13', 'MJ', -118131, NULL, TRUE,  FALSE, FALSE),
       (-1181302, -11814, 'B13', 'MJ', -118132, 7,    FALSE, FALSE, TRUE),
       (-1181303, -11813, 'C13', 'MJ', -118131, 1,    FALSE, FALSE, FALSE),
       (-1181304, -11813, 'D13', 'MJ', -118132, 1,    FALSE, FALSE, FALSE),
       (-1181305, -11813, 'E13', 'MJ', -118132, 1,    FALSE, FALSE, FALSE),
       (-1181306, -11813, 'F13', 'CF', -118132, 1,    FALSE, FALSE, FALSE),
       (-1181307, -11813, 'G13', 'MN', -118132, 1,    FALSE, FALSE, FALSE),
       (-1181308, -11813, 'H13', 'MJ', NULL,    1,    FALSE, FALSE, FALSE);

SELECT is(
    (SELECT array_agg(creditor_account_id ORDER BY creditor_account_id DESC)
       FROM public.v_major_creditor_account_header
      WHERE creditor_account_id BETWEEN -1181308 AND -1181301),
    ARRAY[-1181301,-1181302,-1181303,-1181304,-1181305]::bigint[],
    'one row for each linked MJ, including the inactive Central Authority');
SELECT is_empty(
    'SELECT 1 FROM public.v_major_creditor_account_header WHERE creditor_account_id = -1181399',
    'unknown creditor account has no header');
SELECT is(
    (SELECT to_jsonb(h) FROM public.v_major_creditor_account_header h WHERE creditor_account_id = -1181301),
    '{"creditor_account_id":-1181301,"account_number":"A13","creditor_account_type":"MJ",
      "major_creditor_id":-118131,"major_creditor_name":"Header creditor A","business_unit_id":-11813,
      "business_unit_name":"Header unit A","version_number":null,"hold_payout":true,"awaiting_payout":0}'::jsonb,
    'header preserves account ownership, nullable version, stored hold and empty-history zero');
SELECT is(
    (SELECT jsonb_build_array(major_creditor_name, version_number, hold_payout)
       FROM public.v_major_creditor_account_header WHERE creditor_account_id = -1181302),
    '["Header creditor B",7,false]'::jsonb, 'second master, stored version and false hold');

-- -----------------------------------------------------------------------------
-- Scenario: Calculate each account's signed total at its own latest payout.
-- Setup: A has BACS then CHEQUE, B the reverse, and C shares A's master.
--        D has only pre-cutoff and equal-time rows. E has no transactions.
-- Expected: Only BACS/CHEQUE establish the strict cutoff. Processing flags and
--           statuses have no effect. Each expected value is independently fixed.
-- -----------------------------------------------------------------------------
INSERT INTO public.creditor_transactions (creditor_transaction_id, creditor_account_id, posted_date,
                                          transaction_type, transaction_amount, payment_processed, status)
VALUES (-11813001, -1181301, '2026-01-01 09:00', 'RICHEQ', 100.01, FALSE, NULL),
       (-11813002, -1181301, '2026-01-01 10:00', 'BACS',  -100.01, TRUE,  'C'),
       (-11813003, -1181301, '2026-01-01 10:30', 'CANCHQ',   3.00, FALSE, NULL),
       (-11813004, -1181301, '2026-01-01 11:00', 'CHEQUE', -50.00, FALSE, NULL),
       (-11813005, -1181301, '2026-01-01 11:00', 'CANCHQ',  20.00, TRUE,  'X'),
       (-11813006, -1181301, '2026-01-01 11:01', 'RICHEQ',  75.00, TRUE,  'R'),
       (-11813007, -1181301, '2026-01-01 12:00', 'CANCHQ',  25.00, NULL,  NULL),
       (-11813008, -1181302, '2026-01-01 12:30', 'CHEQUE', -10.00, FALSE, NULL),
       (-11813009, -1181302, '2026-01-01 12:45', 'RICHEQ',   8.00, FALSE, NULL),
       (-11813010, -1181302, '2026-01-01 13:00', 'BACS',   -20.00, TRUE,  NULL),
       (-11813011, -1181302, '2026-01-01 14:00', 'RICHEQ',  40.00, FALSE, NULL),
       (-11813012, -1181303, '2026-01-01 08:00', 'CANCHQ',  -9.91, FALSE, NULL),
       (-11813013, -1181303, '2026-01-01 12:30', 'RICHEQ',   1.25, TRUE,  NULL),
       (-11813014, -1181304, '2026-01-01 07:00', 'RICHEQ',  12.00, FALSE, NULL),
       (-11813015, -1181304, '2026-01-01 08:00', 'BACS',   -12.00, FALSE, NULL),
       (-11813016, -1181304, '2026-01-01 08:00', 'CANCHQ',  14.00, TRUE,  NULL);

SELECT is(
    (SELECT array_agg(awaiting_payout ORDER BY creditor_account_id DESC)
       FROM public.v_major_creditor_account_header
      WHERE creditor_account_id BETWEEN -1181305 AND -1181301),
    ARRAY[100.00, 40.00, -8.66, 0.00, 0.00],
    'both marker orders, account isolation, signed markerless sum and empty sets');

-- -----------------------------------------------------------------------------
-- Scenario: A second read sees current transaction history.
-- Setup: Read A again, then add one qualifying fractional amount.
-- Expected: The repeat is stable, the next read includes the new posting.
-- -----------------------------------------------------------------------------
SELECT is((SELECT awaiting_payout FROM public.v_major_creditor_account_header
            WHERE creditor_account_id = -1181301), 100.00, 'stable repeated account lookup');

INSERT INTO public.creditor_transactions (creditor_transaction_id, creditor_account_id, posted_date,
                                          transaction_type, transaction_amount)
VALUES (-11813017, -1181301, '2026-01-01 15:00', 'CANCHQ', 0.01);
SELECT is((SELECT awaiting_payout FROM public.v_major_creditor_account_header
            WHERE creditor_account_id = -1181301), 100.01, 'next read includes the new posting');

SELECT * FROM finish();
ROLLBACK;
