/**
 * OPAL Program
 *
 * MODULE      : amendments_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the Account Details amendment table and transaction behaviour.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 14/12/2026  Chris Larkin      PO-11819      Add the owning pgTAP suite.
 */

-- OPAL-DB-UPGRADE {"id":"amendments.create","candidate":"ddl/V1_78__create_amendments_table.sql","scope":"both","data":"migration-created-only","inputs":["src/main/resources/db/migration/ddl/V1_6__create_business_units_table.sql","src/main/resources/db/migration/ddl/V1_17__create_associated_record_type_enum.sql","src/main/resources/db/migration/ddl/V1_27__create_creditor_accounts_table.sql","src/main/resources/db/migration/ddl/V1_67__create_amendment_fields_table.sql"],"contract":{"type":"additive","objects":{"created":[{"kind":"table","identity":"public.amendments"},{"kind":"sequence","identity":"public.amendment_id_seq"}],"replaced":[]},"preserve":{"rows":["public.business_units","public.amendment_fields"],"tables":["public.business_units","public.amendment_fields"],"routines":[],"enums":["public.t_associated_record_type_enum"],"sequences":[]},"assertion":"amendments.base"}}

\set ON_ERROR_STOP on
-- -----------------------------------------------------------------------------
-- Scenario: Roll back a backend-owned transaction containing an account edit and its history.
-- Setup: Start from absent guarded IDs. Write a synthetic account, change it, then write its amendment.
-- Expected: Both changes are visible inside the transaction and both rows disappear on full rollback.
-- -----------------------------------------------------------------------------
BEGIN;
DO $fixture$
BEGIN
    IF EXISTS (SELECT 1 FROM public.amendments WHERE function_code = 'A819_REJECT')
       OR EXISTS (SELECT 1 FROM public.business_units
               WHERE business_unit_id IN (31819, 31820) OR business_unit_code = 'A819')
       OR EXISTS (SELECT 1 FROM public.amendment_fields WHERE field_code IN (-11819, -11820))
       OR EXISTS (SELECT 1 FROM public.creditor_accounts WHERE creditor_account_id = -1181901) THEN
        RAISE EXCEPTION 'PO-11819 synthetic fixture collision';
    END IF;
END
$fixture$;
INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language)
VALUES (31819, 'A819', 'Synthetic Amendments Unit', 'Area', false);
INSERT INTO public.amendment_fields (field_code, data_item)
VALUES (-11819, 'Synthetic amendment item');
INSERT INTO public.creditor_accounts
    (creditor_account_id, business_unit_id, account_number, creditor_account_type,
     from_suspense, hold_payout, pay_by_bacs)
VALUES (-1181901, 31819, 'A819-C', 'MN', false, false, false);
UPDATE public.creditor_accounts SET hold_payout = true WHERE creditor_account_id = -1181901;
INSERT INTO public.amendments (business_unit_id, associated_record_type, associated_record_id,
    amended_date, amended_by, field_code, old_value, new_value)
VALUES (31819, 'creditor_accounts', '-1181901', TIMESTAMP '2026-01-05 10:00:00',
    'test-actor', -11819, 'false', 'true')
RETURNING amendment_id AS rolled_id \gset
SELECT EXISTS (
    SELECT 1 FROM public.creditor_accounts c JOIN public.amendments a
      ON a.associated_record_id = c.creditor_account_id::text
    WHERE c.creditor_account_id = -1181901 AND c.hold_payout
      AND a.amendment_id = :rolled_id AND a.new_value = 'true'
) AS saw_pair \gset
ROLLBACK;

BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;
SELECT plan(25);
SELECT ok(:'saw_pair'::boolean, 'the changed account and amendment were visible together');
SELECT ok(NOT EXISTS (SELECT FROM public.amendments WHERE amendment_id = :rolled_id)
      AND NOT EXISTS (SELECT FROM public.creditor_accounts WHERE creditor_account_id = -1181901),
    'full rollback restores the original absence of both records');

-- -----------------------------------------------------------------------------
-- Scenario: Inspect the promoted schema, defaults, owned sequence, keys and indexes.
-- Setup: Read the catalogues in public before creating any positive-case rows.
-- Expected: All eleven ordered column definitions match and the only default generates the ID.
-- -----------------------------------------------------------------------------
SELECT has_table('public', 'amendments', 'the public amendments table exists');
SELECT is((SELECT jsonb_agg(jsonb_build_array(attname::text, format_type(atttypid, atttypmod),
                       attnotnull, col_description(attrelid, attnum)) ORDER BY attnum)
             FROM pg_attribute
            WHERE attrelid = 'public.amendments'::regclass AND attnum > 0 AND NOT attisdropped),
    '[
        ["amendment_id","bigint",true,"Unique ID of this record"],
        ["business_unit_id","smallint",true,"ID of the relating business unit"],
        ["associated_record_type","t_associated_record_type_enum",true,"Type of account receiving the amendment"],
        ["associated_record_id","character varying(30)",true,"Respondent or creditor account ID"],
        ["amended_date","timestamp without time zone",true,"Date the amendment was made"],
        ["amended_by","character varying(20)",true,"ID of the user that made the amendment"],
        ["amended_by_name","character varying(100)",false,"Name of the user who made the amendment."],
        ["field_code","smallint",true,"Code identifying the business amendment item"],
        ["old_value","text",false,"Field value before amendment"],
        ["new_value","text",false,"Field value after amendment"],
        ["function_code","character varying(30)",false,"Function from which the amendment was made. ACCOUNT_DETAILS for amendments created by these journeys."]
    ]'::jsonb, 'column order, types, nullability and all comments match the design');
SELECT is((SELECT jsonb_object_agg(a.attname, pg_get_expr(d.adbin, d.adrelid))
             FROM pg_attrdef d JOIN pg_attribute a ON (d.adrelid, d.adnum) = (a.attrelid, a.attnum)
            WHERE d.adrelid = 'public.amendments'::regclass),
    jsonb_build_object('amendment_id', format('nextval(%L::regclass)', 'public.amendment_id_seq'::regclass::text)),
    'only the identifier has a default');
SELECT is(pg_get_serial_sequence('public.amendments', 'amendment_id')::regclass,
    'public.amendment_id_seq'::regclass, 'amendment_id owns the sequence');
SELECT ok((SELECT seqtypid = 'bigint'::regtype AND seqstart = 1 AND seqincrement = 1
                  AND seqmin = 1 AND seqmax = 9223372036854775807 AND seqcache = 1 AND NOT seqcycle
             FROM pg_sequence WHERE seqrelid = 'public.amendment_id_seq'::regclass),
    'the owned sequence generates ascending bigint identifiers');
SELECT ok((SELECT atttypid = 'public.t_associated_record_type_enum'::regtype FROM pg_attribute
            WHERE attrelid = 'public.amendments'::regclass AND attname = 'associated_record_type'),
    'account type uses the shared public enum');
SELECT is((SELECT array_agg(enumlabel::text ORDER BY enumsortorder) FROM pg_enum
            WHERE enumtypid = 'public.t_associated_record_type_enum'::regtype),
    ARRAY['respondent_accounts','creditor_accounts','creditor_transactions','suspense_transactions'],
    'the existing enum labels are preserved');
SELECT is((SELECT jsonb_object_agg(conname, pg_get_constraintdef(oid))
             FROM pg_constraint WHERE conrelid = 'public.amendments'::regclass AND contype IN ('p','f')),
    jsonb_build_object('amendments_pk', 'PRIMARY KEY (amendment_id)',
        'amendments_business_unit_id_fk', 'FOREIGN KEY (business_unit_id) REFERENCES business_units(business_unit_id)',
        'amendments_field_code_fk', 'FOREIGN KEY (field_code) REFERENCES amendment_fields(field_code)'),
    'the primary key and both named immediate foreign keys reference the expected columns');
SELECT is((SELECT jsonb_object_agg(r.relname, jsonb_build_array(m.amname, i.indisprimary, i.indisunique,
                  i.indisvalid AND i.indisready, i.indnatts, pg_get_indexdef(i.indexrelid, 1, true),
                  i.indpred IS NULL AND i.indexprs IS NULL))
             FROM pg_index i JOIN pg_class r ON r.oid = i.indexrelid JOIN pg_am m ON m.oid = r.relam
            WHERE i.indrelid = 'public.amendments'::regclass),
    '{
        "amendments_pk":["btree",true,true,true,1,"amendment_id",true],
        "amendments_business_unit_id_idx":["btree",false,false,true,1,"business_unit_id",true],
        "amendments_field_code_idx":["btree",false,false,true,1,"field_code",true]
    }'::jsonb, 'the primary and both referencing indexes have the exact columns and properties');

-- -----------------------------------------------------------------------------
-- Scenario: Record additions and removals for the two physical account types.
-- Setup: Create a unit and field independent of the catalogue seed. Supply the UTC time explicitly.
-- Expected: Distinct generated IDs, correct parent references and exact stored values including NULL.
-- -----------------------------------------------------------------------------
DO $fixture$
BEGIN
    IF EXISTS (SELECT 1 FROM public.amendments WHERE function_code = 'A819_REJECT')
       OR EXISTS (SELECT 1 FROM public.business_units
               WHERE business_unit_id IN (31819, 31820) OR business_unit_code = 'A819')
       OR EXISTS (SELECT 1 FROM public.amendment_fields WHERE field_code IN (-11819, -11820))
       OR EXISTS (SELECT 1 FROM public.creditor_accounts WHERE creditor_account_id = -1181901) THEN
        RAISE EXCEPTION 'PO-11819 synthetic fixture collision';
    END IF;
END
$fixture$;
INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language)
VALUES (31819, 'A819', 'Synthetic Amendments Unit', 'Area', false);
INSERT INTO public.amendment_fields (field_code, data_item)
VALUES (-11819, 'Synthetic amendment item');
INSERT INTO public.creditor_accounts
    (creditor_account_id, business_unit_id, account_number, creditor_account_type,
     from_suspense, hold_payout, pay_by_bacs)
VALUES (-1181901, 31819, 'A819-C', 'MN', false, false, false);
INSERT INTO public.amendments (business_unit_id, associated_record_type, associated_record_id,
    amended_date, amended_by, field_code, new_value)
VALUES (31819, 'respondent_accounts', '-1181902', TIMESTAMP '2026-01-05 10:00:00',
    'test-actor', -11819, 'added')
RETURNING amendment_id AS add_id \gset
INSERT INTO public.amendments (business_unit_id, associated_record_type, associated_record_id,
    amended_date, amended_by, amended_by_name, field_code, old_value, function_code)
VALUES (31819, 'creditor_accounts', '-1181901', TIMESTAMP '2026-01-05 10:00:00',
    'test-actor', 'Synthetic Actor', -11819, 'removed', 'ACCOUNT_DETAILS')
RETURNING amendment_id AS remove_id \gset
SELECT isnt(:add_id::bigint, :remove_id::bigint, 'generated amendment identifiers are unique');
SELECT is((SELECT count(*) FROM public.amendments a JOIN public.business_units u USING (business_unit_id)
           JOIN public.amendment_fields f USING (field_code)
           WHERE a.amendment_id IN (:add_id, :remove_id) AND u.business_unit_id = 31819
             AND f.field_code = -11819 AND a.amended_date = TIMESTAMP '2026-01-05 10:00:00'
             AND a.amended_by = 'test-actor'), 2::bigint, 'both stored rows retain their references, time and actor');
SELECT ok((SELECT associated_record_type = 'respondent_accounts' AND associated_record_id = '-1181902'
              AND old_value IS NULL AND new_value = 'added' AND amended_by_name IS NULL AND function_code IS NULL
           FROM public.amendments WHERE amendment_id = :add_id), 'respondent addition stores the optional values');
SELECT ok((SELECT associated_record_type = 'creditor_accounts' AND associated_record_id = '-1181901'
              AND old_value = 'removed' AND new_value IS NULL AND amended_by_name = 'Synthetic Actor'
              AND function_code = 'ACCOUNT_DETAILS' FROM public.amendments WHERE amendment_id = :remove_id),
    'creditor removal retains its old value, display name and function');

-- -----------------------------------------------------------------------------
-- Scenario: A backend rolls back an edit to a previously present account.
-- Setup: Within the disposable transaction save the account, edit hold_payout and insert history.
-- Expected: Rolling back to the savepoint restores the original value and removes this amendment.
-- -----------------------------------------------------------------------------
SAVEPOINT before_account_edit;
UPDATE public.creditor_accounts SET hold_payout = true WHERE creditor_account_id = -1181901;
INSERT INTO public.amendments (business_unit_id, associated_record_type, associated_record_id,
    amended_date, amended_by, field_code, old_value, new_value)
VALUES (31819, 'creditor_accounts', '-1181901', TIMESTAMP '2026-01-05 11:00:00',
    'test-actor', -11819, 'false', 'true')
RETURNING amendment_id AS edit_id \gset
SELECT hold_payout AS edited FROM public.creditor_accounts WHERE creditor_account_id = -1181901 \gset
ROLLBACK TO SAVEPOINT before_account_edit;
RELEASE SAVEPOINT before_account_edit;
SELECT ok(:'edited'::boolean AND (SELECT hold_payout IS FALSE FROM public.creditor_accounts
    WHERE creditor_account_id = -1181901) AND NOT EXISTS (SELECT FROM public.amendments WHERE amendment_id = :edit_id),
    'rolling back an edit restores the existing account and removes just its amendment');

-- -----------------------------------------------------------------------------
-- Scenario: Reject bad references individually and reject missing required ownership, actor or time.
-- Setup: Attempt each insert with valid values for every other required column.
-- Expected: Foreign keys raise 23503, missing mandatory values raise 23502, no rejected row persists.
-- -----------------------------------------------------------------------------
SELECT throws_ok($sql$
    INSERT INTO public.amendments (business_unit_id, field_code, associated_record_type,
        associated_record_id, amended_date, amended_by, function_code)
    VALUES (31819, -11820, 'creditor_accounts', 'reject-field', TIMESTAMP '2026-01-05', 'test-actor', 'A819_REJECT')
$sql$, '23503', NULL, 'unknown field rejected');
SELECT is((SELECT count(*) FROM public.amendments WHERE associated_record_id = 'reject-field'
              AND function_code = 'A819_REJECT'), 0::bigint, 'unknown field leaves no amendment');
SELECT throws_ok($sql$
    INSERT INTO public.amendments (business_unit_id, field_code, associated_record_type,
        associated_record_id, amended_date, amended_by, function_code)
    VALUES (31820, -11819, 'creditor_accounts', 'reject-unit', TIMESTAMP '2026-01-05', 'test-actor', 'A819_REJECT')
$sql$, '23503', NULL, 'unknown unit rejected');
SELECT is((SELECT count(*) FROM public.amendments WHERE associated_record_id = 'reject-unit'
              AND function_code = 'A819_REJECT'), 0::bigint, 'unknown unit leaves no amendment');
SELECT throws_ok($sql$
    INSERT INTO public.amendments (business_unit_id, field_code, associated_record_type,
        associated_record_id, amended_date, amended_by, function_code)
    VALUES (31819, -11819, NULL, 'reject-type', TIMESTAMP '2026-01-05', 'test-actor', 'A819_REJECT')
$sql$, '23502', NULL, 'missing account type rejected');
SELECT throws_ok($sql$
    INSERT INTO public.amendments (business_unit_id, field_code, associated_record_type,
        associated_record_id, amended_date, amended_by, function_code)
    VALUES (31819, -11819, 'creditor_accounts', NULL, TIMESTAMP '2026-01-05', 'test-actor', 'A819_REJECT')
$sql$, '23502', NULL, 'missing account ID rejected');
SELECT throws_ok($sql$
    INSERT INTO public.amendments (business_unit_id, field_code, associated_record_type,
        associated_record_id, amended_date, amended_by, function_code)
    VALUES (31819, -11819, 'creditor_accounts', 'reject-actor', TIMESTAMP '2026-01-05', NULL, 'A819_REJECT')
$sql$, '23502', NULL, 'missing actor rejected');
SELECT throws_ok($sql$
    INSERT INTO public.amendments (business_unit_id, field_code, associated_record_type,
        associated_record_id, amended_by, function_code)
    VALUES (31819, -11819, 'creditor_accounts', 'reject-time', 'test-actor', 'A819_REJECT')
$sql$, '23502', NULL, 'omitted amendment time rejected');
SELECT is((SELECT count(*) FROM public.amendments WHERE function_code = 'A819_REJECT'), 0::bigint,
    'none of the rejected inserts persisted');

SELECT * FROM finish();
ROLLBACK;
