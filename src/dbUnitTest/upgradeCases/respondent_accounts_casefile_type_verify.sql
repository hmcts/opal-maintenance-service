/**
 * OPAL Program
 *
 * MODULE      : respondent_accounts_casefile_type_verify.sql
 *
 * DESCRIPTION : Verify the retained account and the live nullable-type transition.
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
SELECT plan(9);

-- -----------------------------------------------------------------------------
-- Scenario: A retained known account supports unknown and known live types.
-- Setup: The real migration has run after committed synthetic preparation.
-- Expected: Row identity/version are preserved; SQL NULL works, enum still governs.
-- -----------------------------------------------------------------------------
SELECT col_is_null('public', 'respondent_accounts', 'casefile_type', 'candidate permits unknown casefile_type');
SELECT is(col_description('public.respondent_accounts'::regclass,
    (SELECT attnum FROM pg_attribute WHERE attrelid = 'public.respondent_accounts'::regclass
        AND attname = 'casefile_type')),
    'REMO In, REMO Out, or REMO Out (CMS) casefile type. SQL NULL when the case type is unknown on a migrated Respondent account.',
    'candidate documents unknown live case types');
SELECT is((SELECT JSONB_BUILD_ARRAY(respondent_account_id, business_unit_id, account_number,
    casefile_type, version_number) FROM public.respondent_accounts WHERE respondent_account_id = -11804001),
    '[-11804001,31804,"SYN-11804","REMO Out",1]'::JSONB, 'known predecessor identity/type/version survive');
CREATE TEMP TABLE original_account AS SELECT TO_JSONB(a) - 'casefile_type' AS value
    FROM public.respondent_accounts a WHERE respondent_account_id = -11804001;
SELECT lives_ok($sql$UPDATE public.respondent_accounts SET casefile_type = NULL
    WHERE respondent_account_id = -11804001$sql$, 'retained account accepts unknown type');
SELECT ok((SELECT casefile_type IS NULL FROM public.respondent_accounts
    WHERE respondent_account_id = -11804001), 'retained account stores SQL NULL');
SELECT lives_ok($sql$UPDATE public.respondent_accounts SET casefile_type = 'REMO Out (CMS)'
    WHERE respondent_account_id = -11804001$sql$, 'retained unknown account accepts known type');
SELECT is((SELECT casefile_type::TEXT FROM public.respondent_accounts
    WHERE respondent_account_id = -11804001), 'REMO Out (CMS)', 'known value persists');
SELECT is((SELECT TO_JSONB(a) - 'casefile_type' FROM public.respondent_accounts a
    WHERE respondent_account_id = -11804001), (SELECT value FROM original_account),
    'account ID, version and every unrelated field are preserved');
SELECT throws_ok($sql$UPDATE public.respondent_accounts SET casefile_type = 'Unknown'
    WHERE respondent_account_id = -11804001$sql$, '22P02', NULL, 'Unknown remains outside the enum');
SELECT * FROM finish();
ROLLBACK;
