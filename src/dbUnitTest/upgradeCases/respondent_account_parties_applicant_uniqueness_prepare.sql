/**
 * OPAL Program
 *
 * MODULE      : respondent_account_parties_applicant_uniqueness_prepare.sql
 * DESCRIPTION : Prepare valid synthetic Respondent associations at the predecessor.
 *
 * CHANGE HISTORY:
 *
 * Date        Author               Ticket    Nature of Change
 * ----------  -------------------  --------  --------------------------------------
 * 09/12/2026  Senna Semakula-Buuza  PO-12604  Enforce at most one Applicant per Respondent.
 */

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;
SET LOCAL TIME ZONE 'UTC';
DO $guard$
BEGIN
    IF current_database() <> 'opal_maintenance_db_unit_test' OR current_user <> 'postgres' THEN
        RAISE EXCEPTION 'Applicant uniqueness transition requires its disposable database and role';
    END IF;
END;
$guard$;
-- Scenario: The predecessor has the original V1_28 association-table contract.
-- Setup: Check physical catalogue properties before inserting synthetic fixture rows.
-- Expected: The exact two original indexes and all other table properties match V1_28.
SELECT plan(11);
SELECT has_table('public', 'respondent_account_parties', 'respondent_account_parties exists');
SELECT is((SELECT jsonb_agg(jsonb_build_array(attname::text,
        format_type(atttypid, atttypmod), attnotnull,
        col_description(attrelid, attnum)) ORDER BY attnum)
    FROM pg_attribute WHERE attrelid = 'public.respondent_account_parties'::regclass
      AND attnum > 0 AND NOT attisdropped),
    '[
        ["respondent_account_party_id","bigint",true,"Unique identifier of the account association"],
        ["respondent_account_id","bigint",true,"Identifier of the Respondent Account"],
        ["associated_account_id","bigint",true,"Identifier of the associated party, creditor account, or Major Creditor according to association type"],
        ["association_type","t_association_type_enum",true,"Respondent, Applicant, or Central Authority association type"]
    ]'::jsonb,
    'exact ordered columns, physical types, nullability and source comments');
SELECT is((SELECT jsonb_agg(jsonb_build_array(conname::text, contype::text,
        ARRAY(SELECT a.attname::text FROM unnest(c.conkey) WITH ORDINALITY k(attnum, ord)
              JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = k.attnum ORDER BY k.ord),
        condeferrable, condeferred, convalidated) ORDER BY conname::text COLLATE "C")
    FROM pg_constraint c WHERE conrelid = 'public.respondent_account_parties'::regclass
      AND contype IN ('p', 'f', 'u', 'c')),
    '[
        ["rap_respondent_account_id_fk","f",["respondent_account_id"],false,false,true],
        ["respondent_account_parties_pk","p",["respondent_account_party_id"],false,false,true]
    ]'::jsonb,
    'exact constraint names, kinds, keys and immediate validated properties');
SELECT is((SELECT jsonb_agg(jsonb_build_array(c.conname::text, n.nspname::text,
        p.relname::text, ARRAY(SELECT a.attname::text
          FROM unnest(c.confkey) WITH ORDINALITY k(attnum, ord)
          JOIN pg_attribute a ON a.attrelid = c.confrelid AND a.attnum = k.attnum ORDER BY k.ord),
        c.confupdtype::text, c.confdeltype::text, c.confmatchtype::text)
        ORDER BY c.conname::text COLLATE "C")
    FROM pg_constraint c JOIN pg_class p ON p.oid = c.confrelid
    JOIN pg_namespace n ON n.oid = p.relnamespace
    WHERE c.conrelid = 'public.respondent_account_parties'::regclass AND c.contype = 'f'),
    '[
        ["rap_respondent_account_id_fk","public","respondent_accounts",["respondent_account_id"],"a","a","s"]
    ]'::jsonb,
    'exact FK endpoints and keys with NO ACTION update/delete and SIMPLE matching');
SELECT is((SELECT jsonb_agg(jsonb_build_array(r.relname::text, am.amname::text,
        i.indisunique, i.indisprimary, i.indisvalid, i.indisready, i.indnkeyatts, i.indnatts,
        ARRAY(SELECT pg_get_indexdef(i.indexrelid, k, true)
              FROM generate_series(1, i.indnkeyatts) k),
        pg_get_expr(i.indpred, i.indrelid), i.indexprs IS NULL, i.indnullsnotdistinct)
        ORDER BY r.relname::text COLLATE "C")
    FROM pg_index i JOIN pg_class r ON r.oid = i.indexrelid
    JOIN pg_am am ON am.oid = r.relam WHERE i.indrelid = 'public.respondent_account_parties'::regclass),
    '[
        ["respondent_account_parties_pk","btree",true,true,true,true,1,1,["respondent_account_party_id"],null,true,false],
        ["respondent_account_parties_respondent_account_id_idx","btree",false,false,true,true,1,1,["respondent_account_id"],null,true,false]
    ]'::jsonb,
    'exact indexes, ordered keys, uniqueness and valid ready btree properties');
SELECT is(pg_get_serial_sequence('public.respondent_account_parties', 'respondent_account_party_id'),
    'public.respondent_account_party_id_seq', 'sequence is owned by the identifier column');
SELECT is((SELECT jsonb_build_array(seqtypid::regtype::text, seqstart, seqmin,
        seqmax, seqincrement, seqcache, seqcycle)
    FROM pg_sequence WHERE seqrelid = 'public.respondent_account_party_id_seq'::regclass),
    '["bigint",1,1,9223372036854775807,1,1,false]'::jsonb,
    'BIGINT sequence starts at one with increment/cache one and no cycle');
SELECT is((SELECT jsonb_agg(jsonb_build_array(a.attname::text,
        pg_get_expr(d.adbin, d.adrelid)) ORDER BY a.attnum)
    FROM pg_attrdef d JOIN pg_attribute a ON a.attrelid = d.adrelid AND a.attnum = d.adnum
    WHERE d.adrelid = 'public.respondent_account_parties'::regclass),
    '[
        ["respondent_account_party_id","nextval(''respondent_account_party_id_seq''::regclass)"]
    ]'::jsonb,
    'only the identifier has a nextval default; other values are supplied explicitly');
SELECT is((SELECT count(*) FROM pg_trigger
    WHERE tgrelid = 'public.respondent_account_parties'::regclass AND NOT tgisinternal),
    0::bigint, 'no user trigger introduces extra behaviour');
SELECT is((SELECT jsonb_agg(enumlabel::text ORDER BY enumsortorder)
    FROM pg_enum WHERE enumtypid = 'public.t_association_type_enum'::regtype),
    '["Respondent","Applicant","Central Authority"]'::jsonb, 't_association_type_enum exact labels and order');

-- Scenario: Establish predecessor links to retain through the candidate.
-- Setup: Reserve a synthetic Respondent and fixed association identities.
-- Expected: The predecessor contains one valid row for each allowed association type.
DO $guard$
BEGIN
    IF EXISTS (SELECT 1 FROM public.business_units WHERE business_unit_id = 32604 OR business_unit_code = 'AU04')
        OR EXISTS (SELECT 1 FROM public.respondent_accounts WHERE respondent_account_id = -12604001)
        OR EXISTS (SELECT 1 FROM public.respondent_account_parties
                   WHERE respondent_account_party_id IN (-12604011, -12604012, -12604013, -12604014))
        OR NOT EXISTS (SELECT 1 FROM public.maintenance_applications) THEN
        RAISE EXCEPTION 'Applicant upgrade fixture identity or reference data precondition failed';
    END IF;
END;
$guard$;
INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language)
VALUES (32604, 'AU04', 'Synthetic Applicant upgrade unit', 'Area', false);
INSERT INTO public.respondent_accounts
    (respondent_account_id, business_unit_id, account_number, application_id, account_balance,
     orders_balance, orders_amount, payment_period, total_arrears, account_status, last_movement_date,
     date_arrears_last_updated, allow_cheques, cheque_clearance_period, credit_trans_clearance_period,
     casefile_type, interest_flag, indexation, payment_arrangement, version_number)
SELECT -12604001, 32604, 'SYN-AU04', min(application_id), 0, 0, 0, 'Weekly', 0, 'L',
       TIMESTAMP '2026-01-01 12:00:00', TIMESTAMP '2026-01-01 12:00:00', true, 10, 0,
       'REMO In', false, 'None', 'Court', 1
FROM public.maintenance_applications;
-- The table owns only the parent FK. Per-role target validation belongs to the procedure suite.
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (-12604011, -12604001, -12604021, 'Respondent'),
       (-12604012, -12604001, -12604022, 'Applicant'),
       (-12604013, -12604001, -12604023, 'Central Authority');
SELECT results_eq($actual$
    SELECT respondent_account_party_id, respondent_account_id, associated_account_id, association_type::text
    FROM public.respondent_account_parties
    WHERE respondent_account_id = -12604001
    ORDER BY respondent_account_party_id DESC
$actual$, $expected$VALUES
    (-12604011::bigint, -12604001::bigint, -12604021::bigint, 'Respondent'::text),
    (-12604012::bigint, -12604001::bigint, -12604022::bigint, 'Applicant'::text),
    (-12604013::bigint, -12604001::bigint, -12604023::bigint, 'Central Authority'::text)
$expected$, 'all three synthetic link identities and values match');

SELECT * FROM finish();
COMMIT;
