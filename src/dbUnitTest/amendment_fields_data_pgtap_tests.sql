/**
 * OPAL Program
 *
 * MODULE      : amendment_fields_data_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the RM seed, its upgrade delta and repeat/failure behaviour.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 11/12/2026  Chris Larkin  PO-11782      Add catalogue seed coverage.
 */
-- OPAL-DB-UPGRADE {"id":"amendment_fields.seed","candidate":"data/allEnvs/V1_73__insert_amendment_fields_data.sql","scope":"both","data":"migration-created-only","contract":{"type":"data","objects":{"created":[],"replaced":[]},"preserve":{"rows":[],"tables":["public.amendment_fields"],"routines":[],"enums":[],"sequences":[]},"observe":{"rows":["public.amendment_fields"],"sequences":[]},"assertion":"amendment_fields.seed","custom":{"verify":"owner"}}}

\set ON_ERROR_STOP 1
\ir support/upgrade_contract.sql
\if :{?opal_assertion_group}
\else
    \set opal_assertion_group amendment_fields.seed
\endif
SELECT :'opal_phase' IN ('fresh', 'verify')
       AND :'opal_assertion_group' = 'amendment_fields.seed' AS supported_group \gset
\if :supported_group
\else
    DO $guard$ BEGIN RAISE EXCEPTION 'Unexpected amendment field seed phase or assertion group'; END; $guard$;
\endif

BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL statement_timeout = '30s';

-- Independent expected values transcribed from the RM Amendments business table.
CREATE TEMP TABLE expected_rm_fields (
    field_code    SMALLINT PRIMARY KEY,
    data_item     TEXT COLLATE "C" NOT NULL
) ON COMMIT DROP;

INSERT INTO pg_temp.expected_rm_fields (
    field_code,
    data_item
)
SELECT src.code,
       src.label
  FROM (VALUES
    (1, 'Name'),
    (2, 'Date of birth'),
    (3, 'National Insurance number'),
    (4, 'Restrict personal information'),
    (5, 'Address line 1'),
    (6, 'Address line 2'),
    (7, 'Address line 3'),
    (8, 'Address line 4'),
    (9, 'Address line 5'),
    (10, 'Postcode'),
    (11, 'Country'),
    (12, 'Main email address'),
    (13, 'Other email address'),
    (14, 'Main telephone number'),
    (15, 'Other telephone number'),
    (16, 'Alias Name 1'),
    (17, 'Alias Name 2'),
    (18, 'Alias Name 3'),
    (19, 'Alias Name 4'),
    (20, 'Alias Name 5'),
    (21, 'Employer name'),
    (22, 'Employee or employer reference'),
    (23, 'Employer email address'),
    (24, 'Employer telephone number'),
    (25, 'Employer address line 1'),
    (26, 'Employer address line 2'),
    (27, 'Employer address line 3'),
    (28, 'Employer address line 4'),
    (29, 'Employer address line 5'),
    (30, 'Employer postcode'),
    (31, 'Employer country'),
    (32, 'Third-party name or organisation name'),
    (33, 'Relationship to respondent or applicant'),
    (34, 'Third-party reference'),
    (35, 'Third-party address line 1'),
    (36, 'Third-party address line 2'),
    (37, 'Third-party address line 3'),
    (38, 'Third-party address line 4'),
    (39, 'Third-party address line 5'),
    (40, 'Third-party postcode'),
    (41, 'Third-party country'),
    (42, 'Bank account type'),
    (43, 'UK name on account'),
    (44, 'UK sort code'),
    (45, 'UK account number'),
    (46, 'UK payment reference'),
    (47, 'Non-UK name on account'),
    (48, 'Non-UK BIC or SWIFT code'),
    (49, 'Non-UK IBAN'),
    (50, 'Non-UK payment reference'),
    (51, 'Non-UK bank name'),
    (52, 'Non-UK branch or sort code'),
    (53, 'Non-UK account number'),
    (54, 'Case type'),
    (55, 'Account comment'),
    (56, 'REMO reference'),
    (57, 'Central authority reference'),
    (58, 'Central authority selection'),
    (59, 'Foreign authority reference')
  ) AS src(code, label);

\if :is_verify
    SELECT plan(3);

    -- -------------------------------------------------------------------------
    -- Scenario: Only missing source codes are added across the real Flyway transition.
    -- Setup: Shared dispatch verified table metadata and transported the predecessor rows.
    -- Expected: Keep original row text/multiplicity, adding precisely the previously absent keys.
    -- -------------------------------------------------------------------------
    SELECT pg_temp.opal_contract_load(:'opal_contract_json'::jsonb, 'amendment_fields.seed',
                                      '1.73', :'opal_predecessor_version') AS seed_saved \gset
    SELECT :'seed_saved'::jsonb #> '{observed,rows,public.amendment_fields}' AS old_fields \gset
    SELECT is(jsonb_typeof(:'old_fields'::jsonb), 'array'::text, 'predecessor observation is a row array');

    CREATE TEMP TABLE previous_fields AS
        SELECT (r.row_text::jsonb->>'field_code')::smallint AS field_code,
               r.row_text COLLATE "C" AS row_text
          FROM jsonb_array_elements_text(:'old_fields'::jsonb) AS r(row_text);

    SELECT results_eq(
        $$SELECT row_to_json(a)::text COLLATE "C" FROM public.amendment_fields a ORDER BY 1$$,
        $$SELECT row_text FROM previous_fields
          UNION ALL
          SELECT row_to_json(e)::text COLLATE "C" FROM expected_rm_fields e
           WHERE NOT EXISTS (SELECT 1 FROM previous_fields p WHERE p.field_code = e.field_code)
          ORDER BY 1$$,
        'candidate preserves exact predecessor rows and adds only the missing pairs');

    SELECT results_eq(
        $$SELECT a.field_code, a.data_item::text COLLATE "C"
            FROM public.amendment_fields a JOIN expected_rm_fields e USING (field_code) ORDER BY 1$$,
        $$SELECT field_code, data_item FROM expected_rm_fields ORDER BY 1$$,
        'all managed codes have their exact BA labels after upgrade');
\else
    SELECT plan(16);

    -- -------------------------------------------------------------------------
    -- Scenario: Reconcile the latest clean catalogue or the managed range on registered replay.
    -- Setup: Flyway installed the seed before any fixture mutations.
    -- Expected: Exact codes and labels in both directions; one Name and five distinct alias slots.
    -- -------------------------------------------------------------------------
    SELECT results_eq(
        $$SELECT a.field_code, a.data_item::text COLLATE "C" FROM public.amendment_fields a
           WHERE current_setting('opal.upgrade_scenario', true) IS DISTINCT FROM 'amendment_fields.seed'
              OR EXISTS (SELECT 1 FROM expected_rm_fields e WHERE e.field_code = a.field_code)
           ORDER BY 1$$,
        $$SELECT field_code, data_item FROM expected_rm_fields ORDER BY 1$$,
        'installed managed catalogue equals the independent 59-row business catalogue');
    SELECT results_eq(
        $$SELECT field_code FROM public.amendment_fields WHERE field_code BETWEEN 1 AND 59 AND data_item COLLATE "C" = 'Name' ORDER BY 1$$,
        $$VALUES (1::smallint)$$, 'repeated Name applicability has a single catalogue code');
    SELECT results_eq(
        $$SELECT field_code, data_item::text COLLATE "C"
            FROM public.amendment_fields WHERE field_code BETWEEN 16 AND 20 ORDER BY 1$$,
        $$SELECT n::smallint, ('Alias Name ' || (n - 15)) COLLATE "C" FROM generate_series(16,20) n ORDER BY 1$$,
        'each alias position has its own code and label');
    SELECT is((SELECT array_agg(version::text ORDER BY installed_rank) FROM public.flyway_schema_history
               WHERE success AND version IN ('1.66', '1.67', '1.73')),
              ARRAY['1.66', '1.67', '1.73']::text[], 'ticket baseline, table and seed applied in order');

    -- -------------------------------------------------------------------------
    -- Scenario: Execute the installed migration body against a full and a partially populated catalogue.
    -- Setup: Ensure an unrelated code exists and snapshot each row's values and physical identity.
    -- Expected: Exact rerun leaves all values intact; partial rerun inserts just the missing pairs.
    -- -------------------------------------------------------------------------
    INSERT INTO public.amendment_fields (
        field_code,
        data_item
    ) VALUES (
        -30000,
        'Synthetic unrelated item'
    ) ON CONFLICT (field_code) DO NOTHING;
    -- Within this transaction a rewritten row gets a new ctid even if its values are identical.
    CREATE TEMP TABLE full_seed_fixture AS
        SELECT field_code, data_item, ctid AS original_tid FROM public.amendment_fields;
    CREATE TEMP VIEW actual_seed AS
        SELECT pg_read_file('/tmp/opal-db-migrations/data/allEnvs/V1_73__insert_amendment_fields_data.sql') AS body;

    SELECT lives_ok((SELECT body FROM actual_seed), 'exact direct rerun succeeds');
    SELECT results_eq(
        $$SELECT field_code, data_item::text COLLATE "C", ctid FROM public.amendment_fields ORDER BY 1$$,
        $$SELECT field_code, data_item::text COLLATE "C", original_tid FROM full_seed_fixture ORDER BY 1$$,
        'exact rerun keeps every managed and unrelated row without rewriting it');
    SELECT ok(to_regclass('pg_temp.po11782_seed') IS NULL, 'direct rerun released its stage');

    DELETE FROM public.amendment_fields WHERE field_code IN (2,59);
    SELECT lives_ok((SELECT body FROM actual_seed), 'matching partial catalogue is completed');
    SELECT results_eq(
        $$SELECT field_code, data_item::text COLLATE "C" FROM public.amendment_fields ORDER BY 1$$,
        $$SELECT field_code, data_item::text COLLATE "C" FROM full_seed_fixture ORDER BY 1$$,
        'only the missing codes were restored and the unrelated mapping survives');
    SELECT results_eq(
        $$SELECT field_code, ctid FROM public.amendment_fields WHERE field_code NOT IN (2, 59) ORDER BY 1$$,
        $$SELECT field_code, original_tid FROM full_seed_fixture WHERE field_code NOT IN (2, 59) ORDER BY 1$$,
        'partial rerun leaves every pre-existing row untouched');

    -- -------------------------------------------------------------------------
    -- Scenario: A conflict must preserve the original meaning even when an earlier code is missing.
    -- Setup: Change alias slot 1 and remove code 1 in this rolled-back test transaction.
    -- Expected: Deliberate conflict identifies code 16; all rows equal the immediately preceding state.
    -- -------------------------------------------------------------------------
    UPDATE public.amendment_fields SET data_item = 'Synthetic prior label' WHERE field_code = 16;
    DELETE FROM public.amendment_fields WHERE field_code = 1;
    CREATE TEMP TABLE before_conflict AS TABLE public.amendment_fields;

    SELECT throws_ok((SELECT body FROM actual_seed), 'P0001', 'Conflicting RM amendment field code 16',
                     'conflicting existing label fails the real migration');
    SELECT results_eq(
        $$SELECT field_code, data_item::text COLLATE "C" FROM public.amendment_fields ORDER BY 1$$,
        $$SELECT field_code, data_item::text COLLATE "C" FROM before_conflict ORDER BY 1$$,
        'conflicting label, missing code and unrelated rows are preserved');
    SELECT ok(to_regclass('pg_temp.po11782_seed') IS NULL, 'conflicting run rolled back staging');

    -- -------------------------------------------------------------------------
    -- Scenario: A failure during the write cannot leave the earlier candidate row installed.
    -- Setup: Restore the correct alias, remove 59, then inject a constraint rejecting the last insert.
    -- Expected: The write fails on the named fixture constraint; missing 1 and 59 both remain absent.
    -- -------------------------------------------------------------------------
    UPDATE public.amendment_fields SET data_item = 'Alias Name 1' WHERE field_code = 16;
    DELETE FROM public.amendment_fields WHERE field_code = 59;
    ALTER TABLE public.amendment_fields
        ADD CONSTRAINT po11782_reject_last CHECK (field_code <> 59);
    CREATE TEMP TABLE before_late_failure AS TABLE public.amendment_fields;

    CREATE FUNCTION pg_temp.late_seed_error() RETURNS text LANGUAGE plpgsql AS $test$
    DECLARE
        failed_constraint text;

    BEGIN
        EXECUTE (SELECT body FROM actual_seed);
        RETURN 'unexpected success';
    EXCEPTION WHEN check_violation THEN
        GET STACKED DIAGNOSTICS failed_constraint = CONSTRAINT_NAME;

        RETURN SQLSTATE || '/' || failed_constraint;
    END;
    $test$;

    SELECT is(pg_temp.late_seed_error(), '23514/po11782_reject_last'::text,
              'real seed fails on the injected late check');
    SELECT results_eq(
        $$SELECT field_code, data_item::text COLLATE "C" FROM public.amendment_fields ORDER BY 1$$,
        $$SELECT field_code, data_item::text COLLATE "C" FROM before_late_failure ORDER BY 1$$,
        'late failure rolls back the whole candidate write');
    SELECT ok(to_regclass('pg_temp.po11782_seed') IS NULL, 'late failure rolled back staging');
\endif

SELECT * FROM finish();
ROLLBACK;
