/**
 * OPAL Program
 *
 * MODULE      : v_major_creditor_account_at_a_glance_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the Major Creditor At a Glance view contract.
 *
 * CHANGE HISTORY:
 *
 * Date        Author             Ticket        Nature of Change
 * ----------  -----------------  ------------  ----------------------------------------
 * 21/12/2026  Kamil Abdulsalam    PO-11812      Initial Major Creditor view test suite.
 */

-- OPAL-DB-UPGRADE {"id":"v_major_creditor_account_at_a_glance.create","candidate":"ddl/V1_89__create_v_major_creditor_account_at_a_glance.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_major_creditor_account_at_a_glance"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"major_creditor_at_a_glance.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;

SELECT plan(6);

-- -----------------------------------------------------------------------------
-- Scenario: A migrated, read-only view exposes the approved SQL interface.
-- Setup: Inspect the migrated catalogue before inserting fixtures.
-- Expected: The view exists, is read-only and has exactly the agreed ordered columns and types.
-- -----------------------------------------------------------------------------
SELECT has_view('public', 'v_major_creditor_account_at_a_glance', 'exposes the Major Creditor summary view');

SELECT is(
    (SELECT is_updatable::text
       FROM information_schema.views
      WHERE table_schema = 'public' AND table_name = 'v_major_creditor_account_at_a_glance'),
    'NO',
    'the Major Creditor summary view is read-only');

SELECT is(
    (SELECT array_agg(attname::text || ' ' || format_type(atttypid, atttypmod) ORDER BY attnum)
       FROM pg_attribute
      WHERE attrelid = 'public.v_major_creditor_account_at_a_glance'::regclass
        AND attnum > 0 AND NOT attisdropped),
    ARRAY[
        'creditor_account_id bigint',
        'major_creditor_id bigint',
        'name character varying(100)',
        'address_line_1 character varying(35)',
        'address_line_2 character varying(35)',
        'address_line_3 character varying(35)',
        'address_line_4 character varying(35)',
        'address_line_5 character varying(35)',
        'postcode character varying(10)',
        'country_id bigint',
        'version_number bigint'
    ],
    'exposes exactly the agreed column names, order and types');

INSERT INTO public.business_units (
    business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language
)
VALUES (-11812, 'Z8P1', 'Synthetic East Unit', 'Area', false),
       (-11813, 'Z8P2', 'Synthetic West Unit', 'Area', false);

INSERT INTO public.countries (
    country_id, cjs_code, international_code, country_name, date_used_from, active
)
VALUES (-11812030, 998, 'XQV', 'Synthetic Overseas Country', DATE '2020-01-01', true);

INSERT INTO public.major_creditors (
    major_creditor_id, business_unit_id, major_creditor_code, name,
    address_line_1, address_line_2, address_line_3, address_line_4, address_line_5,
    postcode, country_id, active, central_authority
)
VALUES (-11812021, -11812, 'Z8M1', 'Synthetic Overseas Creditor',
        '1 Example Way', 'Suite 42', 'Harbour Quarter', 'Test City', 'Test Province',
        'XZ 24680', -11812030, false, true),
       (-11812022, -11813, 'Z8M2', 'Synthetic Sparse Creditor',
        '2 Example Way', NULL, NULL, NULL, NULL, NULL, NULL, true, false);

INSERT INTO public.creditor_accounts (
    creditor_account_id, business_unit_id, account_number, creditor_account_type,
    major_creditor_id, from_suspense, hold_payout, pay_by_bacs, version_number
)
VALUES (-11812006, -11812, 'T11812-06', 'MJ', -11812021, false, false, true, 3),
       (-11812005, -11813, 'T11812-05', 'MJ', -11812021, false, false, false, 7),
       (-11812004, -11813, 'T11812-04', 'MJ', -11812022, false, false, false, NULL),
       (-11812003, -11812, 'T11812-03', 'MJ', NULL, false, false, false, 1),
       (-11812002, -11812, 'T11812-02', 'MN', -11812021, false, false, false, 1),
       (-11812001, -11812, 'T11812-01', 'CF', -11812021, false, false, false, 1);

-- -----------------------------------------------------------------------------
-- Scenario: Two accounts across owning units share one master with an international address.
-- Setup: The shared master is a Central Authority and inactive for new selections.
-- Expected: Each account appears once with its own ID and version and the complete master address.
-- -----------------------------------------------------------------------------
SELECT results_eq(
    $$SELECT creditor_account_id, major_creditor_id, name::text,
             ARRAY[address_line_1, address_line_2, address_line_3, address_line_4, address_line_5]::text[],
             postcode::text, country_id, version_number
        FROM public.v_major_creditor_account_at_a_glance
       WHERE creditor_account_id IN (-11812006, -11812005)
       ORDER BY creditor_account_id$$,
    $$VALUES
        (-11812006::bigint, -11812021::bigint, 'Synthetic Overseas Creditor',
         ARRAY['1 Example Way', 'Suite 42', 'Harbour Quarter', 'Test City', 'Test Province'],
         'XZ 24680', -11812030::bigint, 3::bigint),
        (-11812005::bigint, -11812021::bigint, 'Synthetic Overseas Creditor',
         ARRAY['1 Example Way', 'Suite 42', 'Harbour Quarter', 'Test City', 'Test Province'],
         'XZ 24680', -11812030::bigint, 7::bigint)$$,
    'returns one row per account with distinct identities and versions and the shared international address');

-- -----------------------------------------------------------------------------
-- Scenario: A linked account has optional master address fields and account version unset.
-- Setup: The sparse master supplies only the required name and first address line.
-- Expected: The account remains visible and every missing value stays null.
-- -----------------------------------------------------------------------------
SELECT results_eq(
    $$SELECT creditor_account_id, major_creditor_id, name::text,
             ARRAY[address_line_1, address_line_2, address_line_3, address_line_4, address_line_5]::text[],
             postcode::text, country_id, version_number
        FROM public.v_major_creditor_account_at_a_glance
       WHERE creditor_account_id = -11812004$$,
    $$VALUES (-11812004::bigint, -11812022::bigint, 'Synthetic Sparse Creditor',
              ARRAY['2 Example Way', NULL, NULL, NULL, NULL], NULL::text, NULL::bigint, NULL::bigint)$$,
    'preserves the linked account and its stored nulls');

-- -----------------------------------------------------------------------------
-- Scenario: Only linked Major Creditor accounts qualify.
-- Setup: Include an unlinked MJ, MN and CF rows with a master, and an unused account ID.
-- Expected: None of those IDs has a summary.
-- -----------------------------------------------------------------------------
SELECT is_empty(
    $$SELECT creditor_account_id
        FROM public.v_major_creditor_account_at_a_glance
       WHERE creditor_account_id IN (-11812003, -11812002, -11812001, -11812000)$$,
    'excludes unlinked MJ, MN, CF and missing accounts');

SELECT * FROM finish();
ROLLBACK;
