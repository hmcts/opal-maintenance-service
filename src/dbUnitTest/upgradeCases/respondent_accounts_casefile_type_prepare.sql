/**
 * OPAL Program
 *
 * MODULE      : respondent_accounts_casefile_type_prepare.sql
 *
 * DESCRIPTION : Retain a known-type synthetic account across the schema upgrade.
 *
 * CHANGE HISTORY:
 *
 * Date        Author            Ticket        Nature of Change
 * ----------  ----------------  ------------  ----------------------------------------
 * 14/12/2026  Kamil Abdulsalam  PO-11804      Verify nullable live case types.
 */

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;
SET LOCAL TIME ZONE 'UTC';
DO $guard$
BEGIN
    IF current_database() <> 'opal_maintenance_db_unit_test' OR current_user <> 'postgres' THEN
        RAISE EXCEPTION 'PO-11804 requires its disposable database and role';
    END IF;
END;
$guard$;
SELECT plan(3);

-- -----------------------------------------------------------------------------
-- Scenario: Prepare a known live account on the mandatory-type predecessor.
-- Setup: Guard deterministic test identifiers and use existing Application data.
-- Expected: The original type/comment and the synthetic stored values match.
-- -----------------------------------------------------------------------------
SELECT col_not_null('public', 'respondent_accounts', 'casefile_type', 'predecessor requires casefile_type');
SELECT is(col_description('public.respondent_accounts'::regclass,
    (SELECT attnum FROM pg_attribute WHERE attrelid = 'public.respondent_accounts'::regclass
        AND attname = 'casefile_type')),
    'REMO In, REMO Out, or REMO Out (CMS) casefile type', 'predecessor column comment');

DO $fixture$
BEGIN
    IF EXISTS (SELECT 1 FROM public.business_units WHERE business_unit_id = 31804 OR business_unit_code = 'N804')
        OR EXISTS (SELECT 1 FROM public.respondent_accounts WHERE respondent_account_id = -11804001)
        OR NOT EXISTS (SELECT 1 FROM public.maintenance_applications) THEN
        RAISE EXCEPTION 'PO-11804 fixture identity or Application prerequisite failed';
    END IF;
END;
$fixture$;
INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    welsh_language
) VALUES (
    31804,
    'N804',
    'Synthetic unknown type upgrade',
    'Area',
    false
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
    version_number
)
SELECT -11804001, 31804, 'SYN-11804', MIN(application_id), 0, 0, 0, 'Weekly', 0, 'L',
       TIMESTAMP '2026-01-01 12:00:00', TIMESTAMP '2026-01-01 12:00:00',
       true, 10, 0, 'REMO Out', false, 'None', 'Court', 1
FROM public.maintenance_applications;
SELECT is((SELECT JSONB_BUILD_ARRAY(respondent_account_id, business_unit_id, account_number,
    casefile_type, version_number) FROM public.respondent_accounts WHERE respondent_account_id = -11804001),
    '[-11804001,31804,"SYN-11804","REMO Out",1]'::JSONB, 'known predecessor fixture is stored');
SELECT * FROM finish();
COMMIT;
