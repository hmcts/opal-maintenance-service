/**
 * OPAL Program
 *
 * MODULE      : creditor_transactions_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the Creditor Transactions base table contract.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 03/12/2026  Chris Larkin  PO-11794      Initial pgTAP test suite.
 */

-- OPAL-DB-UPGRADE {"id":"creditor_transactions.create","candidate":"ddl/V1_68__create_creditor_transactions_table.sql","scope":"both","data":"migration-created-only","inputs":["src/main/resources/db/migration/ddl/V1_6__create_business_units_table.sql","src/main/resources/db/migration/ddl/V1_11__create_maintenance_applications_table.sql","src/main/resources/db/migration/ddl/V1_14__create_draft_casefiles_table.sql","src/main/resources/db/migration/ddl/V1_17__create_associated_record_type_enum.sql","src/main/resources/db/migration/ddl/V1_26__create_respondent_accounts_table.sql","src/main/resources/db/migration/ddl/V1_27__create_creditor_accounts_table.sql"],"contract":{"type":"additive","objects":{"created":[{"kind":"table","identity":"public.creditor_transactions"},{"kind":"enum","identity":"public.t_creditor_transaction_type_enum"},{"kind":"enum","identity":"public.t_creditor_transaction_status_enum"},{"kind":"sequence","identity":"public.creditor_transaction_id_seq"}],"replaced":[]},"preserve":{"rows":["public.creditor_accounts","public.respondent_accounts"],"tables":["public.creditor_accounts","public.respondent_accounts"],"routines":[],"enums":["public.t_associated_record_type_enum"],"sequences":["public.creditor_account_id_seq","public.respondent_account_id_seq"]},"assertion":"creditor_transactions.base"}}

-- The base assertions run on fresh installations and at the registered boundary.
\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;
SET LOCAL TIME ZONE 'UTC';
SELECT plan(35);

-- -----------------------------------------------------------------------------
-- Scenario: The new table has the exact promoted TDIA schema.
-- Setup: Read the PostgreSQL catalogues before inserting any fixture rows.
-- Expected: Exact columns, comments, owned sequence, enum values, keys and indexes.
-- -----------------------------------------------------------------------------
SELECT has_table('public', 'creditor_transactions', 'creditor_transactions exists');
SELECT is((SELECT jsonb_agg(jsonb_build_array(attname::text,
        format_type(atttypid, atttypmod), attnotnull,
        col_description(attrelid, attnum)) ORDER BY attnum)
    FROM pg_attribute
    WHERE attrelid = 'public.creditor_transactions'::regclass AND attnum > 0 AND NOT attisdropped),
    '[
        ["creditor_transaction_id","bigint",true,"Unique ID of this record"],
        ["creditor_account_id","bigint",true,"ID of the creditor account this record belongs to"],
        ["respondent_account_id","bigint",false,"Target transaction linkage; posting contract and referenced lifecycle TBC."],
        ["respondent_transaction_id","bigint",false,"Target transaction linkage; posting contract and referenced lifecycle TBC."],
        ["posted_date","timestamp without time zone",true,"The date the record was posted to the account"],
        ["posted_by","character varying(20)",false,"The ID of the user that posted this transaction"],
        ["posted_by_name","character varying(100)",false,"The name of the user that posted the transaction."],
        ["transaction_type","t_creditor_transaction_type_enum",true,"The code that determines the type of transaction"],
        ["transaction_amount","numeric(18,2)",true,"Transaction amount"],
        ["payment_processed","boolean",false,"Indicates if a transaction has been paid by payout or marked as processed by some internal process so payout will ignore it."],
        ["payment_reference","character varying(10)",false,"The reference number of a cheque or bacs payment"],
        ["status","t_creditor_transaction_status_enum",false,"Indicates if a transaction has been Reversed (R), partially-reversed (P), dishonoured (D), cancelled (X) or cleared/presented (C)."],
        ["status_date","timestamp without time zone",false,"Indicates the date the status was set, if known."],
        ["associated_record_type","t_associated_record_type_enum",false,"Table where relating record that caused this amount is stored"],
        ["associated_record_id","character varying(30)",false,"ID of an associated record"]
    ]'::jsonb, 'the table has the exact ordered columns, types, nullability and comments');
SELECT is((SELECT jsonb_agg(jsonb_build_array(a.attname::text, n.nspname::text, t.typname::text)
        ORDER BY a.attnum)
    FROM pg_attribute a
    JOIN pg_type t ON t.oid = a.atttypid
    JOIN pg_namespace n ON n.oid = t.typnamespace
    WHERE a.attrelid = 'public.creditor_transactions'::regclass
      AND a.attname IN ('transaction_type', 'status', 'associated_record_type') AND NOT a.attisdropped),
    '[
        ["transaction_type","public","t_creditor_transaction_type_enum"],
        ["status","public","t_creditor_transaction_status_enum"],
        ["associated_record_type","public","t_associated_record_type_enum"]
    ]'::jsonb, 'each enum column uses the intended public type');
SELECT is((SELECT jsonb_agg(jsonb_build_array(a.attname::text, pg_get_expr(d.adbin, d.adrelid)) ORDER BY a.attnum)
    FROM pg_attrdef d JOIN pg_attribute a ON a.attrelid = d.adrelid AND a.attnum = d.adnum
    WHERE d.adrelid = 'public.creditor_transactions'::regclass),
    '[["creditor_transaction_id","nextval(''creditor_transaction_id_seq''::regclass)"]]'::jsonb,
    'only the identifier has a sequence-backed default');
SELECT is((SELECT jsonb_agg(jsonb_build_array(c.conname::text, c.contype::text,
        ARRAY(SELECT a.attname::text FROM unnest(c.conkey) WITH ORDINALITY k(attnum, position)
              JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attnum = k.attnum ORDER BY k.position),
        c.condeferrable, c.condeferred, c.convalidated) ORDER BY c.conname::text COLLATE "C")
    FROM pg_constraint c WHERE c.conrelid = 'public.creditor_transactions'::regclass),
    '[
        ["creditor_transactions_creditor_account_id_fk","f",["creditor_account_id"],false,false,true],
        ["creditor_transactions_pk","p",["creditor_transaction_id"],false,false,true],
        ["creditor_transactions_respondent_account_id_fk","f",["respondent_account_id"],false,false,true]
    ]'::jsonb, 'the exact primary and account keys are immediate and validated');
SELECT is((SELECT jsonb_agg(jsonb_build_array(c.conname::text, n.nspname::text, p.relname::text,
        ARRAY(SELECT a.attname::text FROM unnest(c.confkey) WITH ORDINALITY k(attnum, position)
              JOIN pg_attribute a ON a.attrelid = c.confrelid AND a.attnum = k.attnum ORDER BY k.position),
        c.confupdtype::text, c.confdeltype::text, c.confmatchtype::text) ORDER BY c.conname::text COLLATE "C")
    FROM pg_constraint c JOIN pg_class p ON p.oid = c.confrelid
    JOIN pg_namespace n ON n.oid = p.relnamespace
    WHERE c.conrelid = 'public.creditor_transactions'::regclass AND c.contype = 'f'),
    '[
        ["creditor_transactions_creditor_account_id_fk","public","creditor_accounts",["creditor_account_id"],"a","a","s"],
        ["creditor_transactions_respondent_account_id_fk","public","respondent_accounts",["respondent_account_id"],"a","a","s"]
    ]'::jsonb, 'the account foreign keys reference the existing primary keys with NO ACTION');
SELECT is((SELECT jsonb_agg(jsonb_build_array(r.relname::text, am.amname::text,
        i.indisunique, i.indisprimary, i.indisvalid, i.indisready, i.indnkeyatts, i.indnatts,
        ARRAY(SELECT pg_get_indexdef(i.indexrelid, key_position, true)
              FROM generate_series(1, i.indnkeyatts) AS keys(key_position) ORDER BY key_position),
        i.indpred IS NULL, i.indexprs IS NULL)
        ORDER BY r.relname::text COLLATE "C")
    FROM pg_index i JOIN pg_class r ON r.oid = i.indexrelid JOIN pg_am am ON am.oid = r.relam
    WHERE i.indrelid = 'public.creditor_transactions'::regclass),
    '[
        ["creditor_transactions_creditor_account_id_idx","btree",false,false,true,true,3,3,["creditor_account_id","transaction_type","payment_processed"],true,true],
        ["creditor_transactions_pk","btree",true,true,true,true,1,1,["creditor_transaction_id"],true,true],
        ["creditor_transactions_respondent_account_id_idx","btree",false,false,true,true,1,1,["respondent_account_id"],true,true]
    ]'::jsonb, 'the three B-tree indexes have the exact ordered keys and expected properties');
SELECT is(pg_get_serial_sequence('public.creditor_transactions', 'creditor_transaction_id'),
    'public.creditor_transaction_id_seq', 'the sequence is owned by the creditor transaction identifier');
SELECT is((SELECT jsonb_build_array(seqtypid::regtype::text, seqstart, seqmin, seqmax, seqincrement, seqcache, seqcycle)
    FROM pg_sequence WHERE seqrelid = 'public.creditor_transaction_id_seq'::regclass),
    '["bigint",1,1,9223372036854775807,1,1,false]'::jsonb,
    'the ID sequence is BIGINT, starts at one and increments by one with cache one and no cycle');
SELECT is((SELECT array_agg(enumlabel::text ORDER BY enumsortorder)
    FROM pg_enum WHERE enumtypid = 'public.t_creditor_transaction_type_enum'::regtype),
    ARRAY['CANCHQ', 'RICHEQ', 'BACS', 'CHEQUE'], 'the transaction type has the exact initial labels');
SELECT is((SELECT array_agg(enumlabel::text ORDER BY enumsortorder)
    FROM pg_enum WHERE enumtypid = 'public.t_creditor_transaction_status_enum'::regtype),
    ARRAY['R', 'P', 'D', 'X', 'C'], 'the status has the exact initial labels');
SELECT is((SELECT array_agg(enumlabel::text ORDER BY enumsortorder)
    FROM pg_enum WHERE enumtypid = 'public.t_associated_record_type_enum'::regtype),
    ARRAY['respondent_accounts', 'creditor_accounts', 'creditor_transactions', 'suspense_transactions'],
    'the reused associated-record type has the existing labels');
SELECT is((SELECT count(*) FROM public.creditor_transactions), 0::bigint,
    'the base migration does not seed transactions');

-- -----------------------------------------------------------------------------
-- Scenario: The Respondent Transaction integrity objects belong to PO-11956.
-- Setup: Inspect the base migration's constraints and indexes for the nullable column.
-- Expected: There is no foreign key or supporting index on the column.
-- -----------------------------------------------------------------------------
SELECT ok(NOT EXISTS (
    SELECT 1 FROM pg_constraint c
    JOIN pg_attribute a ON a.attrelid = c.conrelid AND a.attname = 'respondent_transaction_id'
    WHERE c.conrelid = 'public.creditor_transactions'::regclass AND c.contype = 'f'
      AND (c.conname = 'creditor_transactions_respondent_transaction_id_fk' OR a.attnum = ANY(c.conkey))
), 'the deferred Respondent Transaction foreign key is absent by name and column');
SELECT ok(NOT EXISTS (
    SELECT 1 FROM pg_index i JOIN pg_class r ON r.oid = i.indexrelid
    JOIN pg_attribute a ON a.attrelid = i.indrelid AND a.attname = 'respondent_transaction_id'
    WHERE i.indrelid = 'public.creditor_transactions'::regclass
      AND (r.relname = 'creditor_transactions_respondent_transaction_id_idx' OR a.attnum = ANY(i.indkey::smallint[]))
), 'the deferred Respondent Transaction lookup index is absent by name and column');

-- Fixtures use explicit IDs for existing parent tables, keeping their sequences untouched.
DO $fixture$
BEGIN
    IF EXISTS (SELECT 1 FROM public.business_units WHERE business_unit_id = 31974 OR business_unit_code = 'CT94')
       OR EXISTS (SELECT 1 FROM public.maintenance_applications WHERE application_id = -11794 OR application_code = 'CT94')
       OR EXISTS (SELECT 1 FROM public.creditor_accounts WHERE creditor_account_id IN (-1179401, -1179499))
       OR EXISTS (SELECT 1 FROM public.respondent_accounts WHERE respondent_account_id IN (-1179402, -1179499)) THEN
        RAISE EXCEPTION 'Creditor Transactions synthetic fixture collision';
    END IF;
END
$fixture$;
INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    welsh_language
) VALUES (
    31974,
    'CT94',
    'Synthetic Creditor Transaction Unit',
    'Area',
    false
);
INSERT INTO public.maintenance_applications (
    application_id,
    application_code,
    application_title,
    application_group,
    active,
    date_used_from
) VALUES (
    -11794,
    'CT94',
    'Synthetic Application',
    'Synthetic',
    true,
    DATE '2026-01-01'
);
INSERT INTO public.creditor_accounts (
    creditor_account_id,
    business_unit_id,
    account_number,
    creditor_account_type,
    from_suspense,
    hold_payout,
    pay_by_bacs
) VALUES (
    -1179401,
    31974,
    'CT-P11794-C',
    'MN',
    false,
    false,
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
) VALUES (
    -1179402,
    31974,
    'CT-P11794-R',
    -11794,
    0,
    0,
    0,
    'Weekly',
    0,
    'L',
    TIMESTAMP '2026-01-01 12:00:00',
    TIMESTAMP '2026-01-01 12:00:00',
    true,
    10,
    0,
    'REMO In',
    false,
    'None',
    'Court',
    1
);

-- -----------------------------------------------------------------------------
-- Scenario: Insert transactions with generated IDs and distinct payment states.
-- Setup: Link valid accounts, include a nullable and an unchecked respondent link,
--        and supply TRUE, FALSE, explicit NULL and an omitted payment flag.
-- Expected: Unique positive IDs, preserved links and flags, and only FALSE qualifies
--           for an unprocessed-payment predicate.
-- -----------------------------------------------------------------------------
CREATE TEMP TABLE ct_payment_rows (
    payment_case text PRIMARY KEY,
    transaction_id bigint NOT NULL
) ON COMMIT DROP;

WITH inserted AS (
    INSERT INTO public.creditor_transactions (
        creditor_account_id,
        respondent_account_id,
        posted_date,
        transaction_type,
        transaction_amount,
        payment_reference,
        payment_processed
    )
    SELECT -1179401, -1179402, TIMESTAMP '2026-01-01 12:00:00', 'BACS'::public.t_creditor_transaction_type_enum, 12.34, payment_case, processed
    FROM (VALUES ('true', true), ('false', false), ('null', NULL::boolean)) AS cases(payment_case, processed)
    RETURNING creditor_transaction_id, payment_reference
)
INSERT INTO ct_payment_rows (payment_case, transaction_id)
SELECT payment_reference, creditor_transaction_id FROM inserted;

WITH inserted AS (
    INSERT INTO public.creditor_transactions (
        creditor_account_id,
        respondent_transaction_id,
        posted_date,
        transaction_type,
        transaction_amount,
        associated_record_type,
        associated_record_id
    ) VALUES (
        -1179401,
        -1179499,
        TIMESTAMP '2026-01-01 12:00:00',
        'CHEQUE',
        23.45,
        'creditor_accounts',
        '-1179401'
    )
    RETURNING creditor_transaction_id
)
INSERT INTO ct_payment_rows (payment_case, transaction_id)
SELECT 'omitted', creditor_transaction_id FROM inserted;

SELECT ok((SELECT count(*) = 4 AND count(DISTINCT transaction_id) = 4 AND min(transaction_id) > 0
    FROM ct_payment_rows), 'omitting each ID generates a distinct positive identifier');
SELECT is((SELECT jsonb_agg(jsonb_build_array(f.payment_case, t.payment_processed) ORDER BY f.payment_case)
    FROM ct_payment_rows f JOIN public.creditor_transactions t ON t.creditor_transaction_id = f.transaction_id),
    '[["false",false],["null",null],["omitted",null],["true",true]]'::jsonb,
    'explicit payment states round trip and an omitted flag remains unknown');
SELECT is((SELECT array_agg(f.payment_case)
    FROM ct_payment_rows f JOIN public.creditor_transactions t ON t.creditor_transaction_id = f.transaction_id
    WHERE t.payment_processed IS FALSE),
    ARRAY['false'], 'the unprocessed predicate selects exactly the explicit FALSE row');
SELECT is((SELECT jsonb_build_array(t.creditor_account_id, t.respondent_account_id)
    FROM ct_payment_rows f JOIN public.creditor_transactions t ON t.creditor_transaction_id = f.transaction_id
    WHERE f.payment_case = 'true'), '[-1179401,-1179402]'::jsonb, 'the valid account links persist');
SELECT is((SELECT jsonb_build_array(t.respondent_account_id, t.respondent_transaction_id,
        t.associated_record_type, t.associated_record_id, t.status)
    FROM ct_payment_rows f JOIN public.creditor_transactions t ON t.creditor_transaction_id = f.transaction_id
    WHERE f.payment_case = 'omitted'), '[null,-1179499,"creditor_accounts","-1179401",null]'::jsonb,
    'optional and unchecked links, polymorphic association and null status persist');

-- -----------------------------------------------------------------------------
-- Scenario: Primary and account keys reject invalid writes and linked-parent deletion.
-- Setup: Reuse the valid, linked transaction and an ID absent from both account tables.
-- Expected: Native integrity SQLSTATEs and the valid fixture rows remain intact.
-- -----------------------------------------------------------------------------
SELECT throws_ok($sql$
    INSERT INTO public.creditor_transactions (
        creditor_transaction_id,
        creditor_account_id,
        posted_date,
        transaction_type,
        transaction_amount
    )
    SELECT transaction_id, -1179401, TIMESTAMP '2026-01-01 12:00:00', 'BACS'::public.t_creditor_transaction_type_enum, 12.34
    FROM ct_payment_rows WHERE payment_case = 'true'
$sql$, '23505', NULL, 'the primary key rejects a duplicate explicitly supplied ID');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET creditor_account_id = -1179499
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '23503', NULL, 'a missing Creditor Account is rejected');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET respondent_account_id = -1179499
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '23503', NULL, 'a missing Respondent Account is rejected');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET creditor_account_id = NULL
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '23502', NULL, 'the required Creditor Account rejects NULL');
SELECT throws_ok('DELETE FROM public.creditor_accounts WHERE creditor_account_id = -1179401',
    '23503', NULL, 'a linked Creditor Account cannot be deleted');
SELECT throws_ok('DELETE FROM public.respondent_accounts WHERE respondent_account_id = -1179402',
    '23503', NULL, 'a linked Respondent Account cannot be deleted');
SELECT ok(EXISTS (
    SELECT 1 FROM ct_payment_rows f
    JOIN public.creditor_transactions t ON t.creditor_transaction_id = f.transaction_id
    JOIN public.creditor_accounts c ON c.creditor_account_id = t.creditor_account_id
    JOIN public.respondent_accounts r ON r.respondent_account_id = t.respondent_account_id
    WHERE f.payment_case = 'true' AND c.creditor_account_id = -1179401 AND r.respondent_account_id = -1179402
), 'failed parent deletion leaves the linked parents and transaction intact');

-- -----------------------------------------------------------------------------
-- Scenario: Amounts obey numeric precision and scale.
-- Setup: Store zero, a negative value, the maximum positive amount and excess scale.
-- Expected: Values retain cents or round to cents, and excess precision is rejected.
-- -----------------------------------------------------------------------------
WITH inserted AS (
    INSERT INTO public.creditor_transactions (
        creditor_account_id,
        posted_date,
        transaction_type,
        transaction_amount
    )
    SELECT -1179401, TIMESTAMP '2026-01-01 12:00:00', 'BACS'::public.t_creditor_transaction_type_enum, amount
    FROM (VALUES (0.00), (-12.34), (9999999999999999.99), (1.235)) AS amounts(amount)
    RETURNING transaction_amount
)
SELECT is((SELECT array_agg(transaction_amount ORDER BY transaction_amount) FROM inserted),
    ARRAY[-12.34, 0.00, 1.24, 9999999999999999.99]::numeric[],
    'stored amounts preserve cents and round excess scale to two decimal places');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET transaction_amount = 10000000000000000.00
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '22003', NULL, 'a value with more than 16 integer digits overflows numeric(18,2)');

-- -----------------------------------------------------------------------------
-- Scenario: The initial enum labels are accepted and required fields reject NULL.
-- Setup: Store all type and status labels and attempt unsupported or null writes.
-- Expected: The approved labels round trip and invalid writes fail with native SQLSTATEs.
-- -----------------------------------------------------------------------------
WITH inserted AS (
    INSERT INTO public.creditor_transactions (
        creditor_account_id,
        posted_date,
        transaction_type,
        transaction_amount,
        status
    )
    SELECT -1179401, TIMESTAMP '2026-01-01 12:00:00', type_label::public.t_creditor_transaction_type_enum,
        12.34, status_label::public.t_creditor_transaction_status_enum
    FROM (VALUES ('CANCHQ', 'R'), ('RICHEQ', 'P'), ('BACS', 'D'), ('CHEQUE', 'X'), ('CHEQUE', 'C'))
        AS enum_cases(type_label, status_label)
    RETURNING transaction_type, status
)
SELECT is((SELECT jsonb_agg(jsonb_build_array(transaction_type, status) ORDER BY status) FROM inserted),
    '[["CANCHQ","R"],["RICHEQ","P"],["BACS","D"],["CHEQUE","X"],["CHEQUE","C"]]'::jsonb,
    'all initial transaction type and status labels can be stored');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET transaction_type = 'UNSUPPORTED'
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '22P02', NULL, 'an unsupported transaction type is rejected');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET status = 'Z'
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '22P02', NULL, 'an unsupported status is rejected');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET transaction_type = NULL
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '23502', NULL, 'the required transaction type rejects NULL');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET posted_date = NULL
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '23502', NULL, 'the required posted timestamp rejects NULL');
SELECT throws_ok($sql$
    UPDATE public.creditor_transactions SET transaction_amount = NULL
    WHERE creditor_transaction_id = (SELECT transaction_id FROM ct_payment_rows WHERE payment_case = 'true')
$sql$, '23502', NULL, 'the required transaction amount rejects NULL');

SELECT * FROM finish();
ROLLBACK;
