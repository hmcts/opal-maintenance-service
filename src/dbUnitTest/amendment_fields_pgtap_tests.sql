/**
 * OPAL Program
 *
 * MODULE      : amendment_fields_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the RM amendment-field catalogue and its database constraints.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 03/12/2026  Chris Larkin  PO-11793      Initial pgTAP test suite.
 * 11/12/2026  Chris Larkin  PO-11782      Preserve pre-seed checks during registered replay.
 */
-- OPAL-DB-UPGRADE {"id":"amendment_fields.create","candidate":"ddl/V1_67__create_amendment_fields_table.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"table","identity":"public.amendment_fields"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"amendment_fields.schema"}}

\set ON_ERROR_STOP 1
\if :{?opal_assertion_group}
\else
    \set opal_assertion_group amendment_fields.latest
\endif
SELECT :'opal_assertion_group' IN ('amendment_fields.schema', 'amendment_fields.latest') AS supported_group,
       :'opal_assertion_group' = 'amendment_fields.schema' AS pre_seed
\gset
\if :supported_group
\else
    DO $group$ BEGIN RAISE EXCEPTION 'Unknown amendment_fields assertion group'; END; $group$;
\endif

BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
\if :pre_seed
    SELECT plan(15);
\else
    SELECT plan(14);
\endif

-- -----------------------------------------------------------------------------
-- Scenario: The migration creates the exact catalogue contract.
-- Setup: Flyway has applied the schema migration.
-- Expected: The TDIA columns, key and comments exist without additional defaults or indexes.
-- -----------------------------------------------------------------------------
SELECT has_table('public', 'amendment_fields', 'amendment_fields exists');
SELECT results_eq(
    $$SELECT attname::text COLLATE "default", pg_catalog.format_type(atttypid, atttypmod), attnotnull
        FROM pg_catalog.pg_attribute
       WHERE attrelid = 'public.amendment_fields'::regclass AND attnum > 0 AND NOT attisdropped
       ORDER BY attnum$$,
    $$VALUES ('field_code'::text, 'smallint'::text, true),
             ('data_item'::text, 'character varying(50)'::text, true)$$,
    'exact columns, types and nullability');
SELECT results_eq(
    $$SELECT conname::text COLLATE "default", pg_catalog.pg_get_constraintdef(oid)
        FROM pg_catalog.pg_constraint
       WHERE conrelid = 'public.amendment_fields'::regclass$$,
    $$VALUES ('amendment_fields_pk'::text, 'PRIMARY KEY (field_code)'::text)$$,
    'the named primary key is the only table constraint');
SELECT is_empty(
    $$SELECT attname FROM pg_catalog.pg_attribute
       WHERE attrelid = 'public.amendment_fields'::regclass AND attnum > 0 AND NOT attisdropped
         AND (atthasdef OR attidentity <> '' OR attgenerated <> '')$$,
    'field codes and labels have no defaults or generated values');
SELECT is((SELECT count(*)::integer FROM pg_catalog.pg_index
           WHERE indrelid = 'public.amendment_fields'::regclass), 1, 'only the key index exists');
SELECT is((SELECT pg_catalog.col_description(attrelid, attnum) FROM pg_catalog.pg_attribute
           WHERE attrelid = 'public.amendment_fields'::regclass AND attname = 'field_code'),
          'Numeric code assigned to the auditable field.', 'field_code has its TDIA comment');
SELECT is((SELECT pg_catalog.col_description(attrelid, attnum) FROM pg_catalog.pg_attribute
           WHERE attrelid = 'public.amendment_fields'::regclass AND attname = 'data_item'),
          'Name of the data item represented by the field code.', 'data_item has its TDIA comment');

-- -----------------------------------------------------------------------------
-- Scenario: The schema can be delivered independently of reference data.
-- Setup: Registered replay has stopped at V1_67, before the seed migration.
-- Expected: The catalogue has zero rows at the pre-seed boundary.
-- -----------------------------------------------------------------------------
\if :pre_seed
    SELECT is_empty('SELECT 1 FROM public.amendment_fields', 'schema migration leaves the catalogue empty');
\endif

-- -----------------------------------------------------------------------------
-- Scenario: The catalogue enforces key, required value and size invariants.
-- Setup: Insert one synthetic 50-character label in this rolled-back test transaction.
-- Expected: The label is stored intact and every rejected write preserves the fixture and the surrounding catalogue.
-- -----------------------------------------------------------------------------
CREATE TEMP TABLE schema_before AS TABLE public.amendment_fields;
SELECT lives_ok($sql$
    INSERT INTO public.amendment_fields (
        field_code,
        data_item
    ) VALUES (
        32001,
        repeat('A', 50)
    )
$sql$, 'accepts a 50-character label');
SELECT is((SELECT data_item::text FROM public.amendment_fields WHERE field_code = 32001),
          repeat('A', 50), 'stores the full 50-character label');
SELECT throws_ok($sql$
    INSERT INTO public.amendment_fields (
        field_code,
        data_item
    ) VALUES (
        32001,
        'duplicate'
    )
$sql$, '23505', NULL, 'rejects a duplicate code');
SELECT throws_ok($sql$
    INSERT INTO public.amendment_fields (
        data_item
    ) VALUES (
        'missing code'
    )
$sql$, '23502', NULL, 'rejects a missing field_code');
SELECT throws_ok($sql$
    INSERT INTO public.amendment_fields (
        field_code
    ) VALUES (
        32002
    )
$sql$, '23502', NULL, 'rejects a missing data_item');
SELECT throws_ok($sql$
    INSERT INTO public.amendment_fields (
        field_code,
        data_item
    ) VALUES (
        32003,
        repeat('B', 51)
    )
$sql$, '22001', NULL, 'rejects a 51-character label');
SELECT results_eq($$SELECT field_code, data_item::text FROM public.amendment_fields ORDER BY field_code$$,
                  $$SELECT field_code, data_item::text FROM schema_before
                    UNION ALL SELECT 32001::smallint, repeat('A', 50)
                    ORDER BY 1$$, 'only the successful fixture row was added');

SELECT * FROM finish();
ROLLBACK;
