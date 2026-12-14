/**
 * OPAL Program
 *
 * MODULE      : parties_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the Parties schema and integrity rules.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 03/10/2026  Chris Larkin  PO-10654      Initial pgTAP test suite.
 * 14/12/2026  Senna Semakula-Buuza  PO-11803  Cover additive telephone storage and predecessor preservation.
 * 14/12/2026  Senna Semakula-Buuza  PO-11803  Verify final columns, preserved rows and publication.
 */

-- OPAL-DB-UPGRADE {"id":"parties.telephone_columns","candidate":"ddl/V1_74__add_parties_telephone_numbers.sql","scope":"both","data":"approved-synthetic","inputs":["src/main/resources/db/migration/ddl/V1_2__create_countries_table.sql","src/main/resources/db/migration/data/allEnvs/V1_5__insert_countries_reference_data.sql","src/main/resources/db/migration/ddl/V1_20__create_parties_table.sql","src/main/resources/db/migration/ddl/V1_56__create_p_insert_parties_procedure.sql"],"contract":{"type":"data","objects":{"created":[],"replaced":[]},"preserve":{"rows":["public.countries"],"tables":["public.countries"],"routines":["public.p_insert_parties(json,public.t_party_account_type_enum)"],"enums":["public.t_party_account_type_enum"],"sequences":["public.party_id_seq","public.country_id_seq"]},"observe":{"rows":["public.parties"],"sequences":[]},"assertion":"parties.telephone_columns","custom":{"prepare":"src/dbUnitTest/upgradeCases/parties_telephone_columns_prepare.sql","verify":"src/dbUnitTest/upgradeCases/parties_telephone_columns_verify.sql"}}}
-- Approved data scenario: PO-11803, approved 14 December 2026.
-- Two predecessor Parties: distinct home/business/mobile values and an unrelated Party.
-- OPAL-DB-UPGRADE {"id":"parties.telephone_removal","candidate":"ddl/V1_76__drop_parties_legacy_telephone_columns.sql","scope":"both","data":"approved-synthetic","inputs":["src/main/resources/db/migration/ddl/V1_2__create_countries_table.sql","src/main/resources/db/migration/data/allEnvs/V1_5__insert_countries_reference_data.sql","src/main/resources/db/migration/ddl/V1_20__create_parties_table.sql","src/main/resources/db/migration/ddl/V1_56__create_p_insert_parties_procedure.sql","src/main/resources/db/migration/ddl/V1_74__add_parties_telephone_numbers.sql","src/main/resources/db/migration/ddl/V1_75__update_p_insert_parties_telephone_columns.sql"],"contract":{"type":"data","objects":{"created":[],"replaced":[]},"preserve":{"rows":["public.countries"],"tables":["public.countries"],"routines":["public.p_insert_parties(json,public.t_party_account_type_enum)"],"enums":["public.t_party_account_type_enum"],"sequences":["public.party_id_seq","public.country_id_seq"]},"observe":{"rows":["public.parties"],"sequences":[]},"assertion":"parties.telephone_removal","custom":{"prepare":"src/dbUnitTest/upgradeCases/parties_telephone_drop_prepare.sql","verify":"owner"}}}
-- Approved data scenario: PO-11803 removal, 14 December 2026. Legacy-only, switched-writer and five-value control Parties.

-- PO-10654: V1_20__create_parties_table.sql
-- Boundary applicability: fresh DB-01; direct PostgreSQL catalogue and behaviour.
-- V1_20 initial delivery had a fresh-only exception. PO-11803 also exercises registered upgrade.
-- PO-11803 checks the coexisting publication contract in both fixed profiles.
-- Expected literals were checked independently against promoted TDIA v162 and the approved plan.
\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;
SET LOCAL TIME ZONE 'UTC';
\if :{?opal_assertion_group}
\else
    \set opal_assertion_group parties.telephone_removal
\endif
SELECT :'opal_assertion_group' = 'parties.telephone_columns' AS cv_expanded,
       :'opal_assertion_group' IN ('parties.telephone_columns','parties.telephone_removal') AS cv_valid,
       :'opal_phase' = 'verify' AS cv_verify \gset
\if :cv_valid
\else
    DO $guard$ BEGIN RAISE EXCEPTION 'Unknown Parties assertion group'; END; $guard$;
\endif
\if :cv_verify
-- Scenario: Remove exactly the three old keys across the entire predecessor row set.
-- Setup: Reinsert observed old values into a comparison projection only.
-- Expected: Exact original row text, IDs and multiplicity, including unrelated rows.
\ir ../support/upgrade_contract.sql
SELECT plan(3);
SELECT pg_temp.opal_contract_load(
    :'opal_contract_json'::jsonb, :'opal_scenario_id', :'opal_candidate_version', :'opal_predecessor_version'
) AS saved \gset
WITH previous AS (
    SELECT value::jsonb AS original
    FROM jsonb_array_elements_text(:'saved'::jsonb #> '{observed,rows,public.parties}')
), reconstructed AS (
    SELECT p.party_id, p.organisation, p.organisation_name, p.foreign_authority_reference,
           p.surname, p.forenames, p.title, p.birth_date, p.national_insurance_number,
           p.address_line_1, p.address_line_2, p.address_line_3, p.address_line_4, p.address_line_5, p.postcode,
           original->>'telephone_home' AS telephone_home, original->>'telephone_business' AS telephone_business,
           original->>'telephone_mobile' AS telephone_mobile, p.email_1, p.email_2,
           p.restrict_personal_information, p.restriction_reason, p.country_id, p.account_type, p.last_changed_date,
           p.main_telephone_number, p.other_telephone_number
    FROM public.parties p LEFT JOIN previous ON (original->>'party_id')::bigint = p.party_id
), serialized AS (
    SELECT row_to_json(r)::text AS row_text FROM reconstructed r
)
SELECT is((SELECT coalesce(jsonb_agg(row_text ORDER BY row_text), '[]'::jsonb) FROM serialized),
          :'saved'::jsonb #> '{observed,rows,public.parties}', 'all surviving Party values and IDs are preserved');
SELECT is((SELECT count(*) FROM pg_attribute WHERE attrelid = 'public.parties'::regclass AND NOT attisdropped
           AND attname IN ('telephone_home','telephone_business','telephone_mobile')), 0::bigint,
          'all three retired columns are absent');
SELECT results_eq(
    $actual$SELECT party_id, main_telephone_number::text, other_telephone_number::text
            FROM public.parties WHERE party_id IN (-11802012, -11802011) ORDER BY party_id$actual$,
    $expected$VALUES (-11802012::bigint, 'NEW-4'::text, 'NEW-5'::text),
                     (-11802011::bigint, NULL::text, NULL::text)$expected$,
    'control retains newer values and legacy-only row receives no backfill'
);
\else
\if :cv_expanded
SELECT plan(115);
\else
SELECT plan(106);
\endif

DO $fixture$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM public.countries) THEN
        RAISE EXCEPTION 'Required reference data missing';
    END IF;
END
$fixture$;
CREATE TEMP TABLE cv_reference AS SELECT (SELECT min(country_id) FROM public.countries) AS country_id;
CREATE TEMP TABLE cv_subject (id BIGINT PRIMARY KEY);
CREATE TEMP TABLE cv_created (id BIGINT PRIMARY KEY, scenario TEXT UNIQUE NOT NULL);

-- ---------------------------------------------------------------------------
-- Scenario: The promoted table has exactly the declared physical columns.
-- Setup:    Inspect the ordered column list, PostgreSQL types and nullability.
-- Expected: Every source-defined column matches, including optional fields.
-- ---------------------------------------------------------------------------

SELECT has_table('public', 'parties', 'public.parties exists');

SELECT is(
    (SELECT jsonb_agg(jsonb_build_array(
        attname::text, format_type(atttypid, atttypmod), attnotnull
    ) ORDER BY attnum)
    FROM pg_attribute
    WHERE attrelid = 'public.parties'::regclass AND attnum > 0 AND NOT attisdropped),
    CASE WHEN :'cv_expanded'::boolean THEN
    '[["party_id","bigint",true],["organisation","boolean",false],["organisation_name","character varying(80)",false],["foreign_authority_reference","text",false],["surname","character varying(50)",false],["forenames","character varying(50)",false],["title","character varying(20)",false],["birth_date","date",false],["national_insurance_number","character varying(10)",false],["address_line_1","character varying(35)",true],["address_line_2","character varying(35)",false],["address_line_3","character varying(35)",false],["address_line_4","character varying(35)",false],["address_line_5","character varying(35)",false],["postcode","character varying(10)",false],["telephone_home","character varying(35)",false],["telephone_business","character varying(35)",false],["telephone_mobile","character varying(35)",false],["email_1","character varying(80)",false],["email_2","character varying(80)",false],["restrict_personal_information","boolean",true],["restriction_reason","text",false],["country_id","bigint",true],["account_type","t_party_account_type_enum",false],["last_changed_date","timestamp without time zone",false],["main_telephone_number","character varying(35)",false],["other_telephone_number","character varying(35)",false]]'::jsonb
    ELSE
    '[["party_id","bigint",true],["organisation","boolean",false],["organisation_name","character varying(80)",false],["foreign_authority_reference","text",false],["surname","character varying(50)",false],["forenames","character varying(50)",false],["title","character varying(20)",false],["birth_date","date",false],["national_insurance_number","character varying(10)",false],["address_line_1","character varying(35)",true],["address_line_2","character varying(35)",false],["address_line_3","character varying(35)",false],["address_line_4","character varying(35)",false],["address_line_5","character varying(35)",false],["postcode","character varying(10)",false],["email_1","character varying(80)",false],["email_2","character varying(80)",false],["restrict_personal_information","boolean",true],["restriction_reason","text",false],["country_id","bigint",true],["account_type","t_party_account_type_enum",false],["last_changed_date","timestamp without time zone",false],["main_telephone_number","character varying(35)",false],["other_telephone_number","character varying(35)",false]]'::jsonb END,
    'exact ordered columns, physical types and nullability'
);

-- ---------------------------------------------------------------------------
-- Scenario: All column comments retain the promoted TDIA descriptions.
-- Setup:    Read comments in physical column order.
-- Expected: Every comment equals the independently checked source wording.
-- ---------------------------------------------------------------------------

SELECT is(
    (SELECT array_agg(col_description(attrelid, attnum) ORDER BY attnum)
     FROM pg_attribute
     WHERE attrelid = 'public.parties'::regclass AND attnum > 0 AND NOT attisdropped),
    ARRAY[
        'Unique identifier of the party',
        'Whether the party is an organisation rather than a person',
        'Organisation name; null for a person',
        'Reference supplied if the party is an organisation',
        'Person surname; null for an organisation',
        'Person forenames; null for an organisation',
        'Person title; null for an organisation',
        'Person date of birth',
        'Person National Insurance number',
        'Address line 1',
        'Address line 2',
        'Address line 3',
        'Address line 4',
        'Address line 5',
        'Postcode'
    ]::text[] || CASE WHEN :'cv_expanded'::boolean
        THEN ARRAY['Home telephone number','Business telephone number','Mobile telephone number']
        ELSE ARRAY[]::text[] END || ARRAY[
        'Primary email address',
        'Secondary email address',
        'Whether access to the party''s personal information is restricted',
        'Reason personal information is restricted; mandatory only when the restriction flag is selected',
        'Country where the party resides',
        'Account type boundary used to prevent cross-account party merging',
        'Date the party was last changed',
        'Persist the explicitly mapped main telephone number.',
        'Persist the explicitly mapped other telephone number.'
    ]::text[],
    'all column comments match the promoted TDIA verbatim'
);

-- ---------------------------------------------------------------------------
-- Scenario: Only the declared keys and indexes are installed.
-- Setup:    Inspect named constraints, PK columns, index keys and index properties.
-- Expected: No extra uniqueness, CHECK, index or user trigger is introduced.
-- ---------------------------------------------------------------------------

SELECT is(
    (SELECT array_agg(conname::text ORDER BY conname) FROM pg_constraint
     WHERE conrelid = 'public.parties'::regclass AND contype IN ('p', 'u', 'f', 'c')),
    ARRAY['parties_country_id_fk', 'parties_pk']::text[],
    'exact table constraint inventory, including the absence of business CHECKs'
);

SELECT col_is_pk('public', 'parties', 'party_id', 'party_id is the sole primary-key column');

SELECT is(
    (SELECT array_agg(indexname::text ORDER BY indexname) FROM pg_indexes
     WHERE schemaname = 'public' AND tablename = 'parties'),
    ARRAY['parties_country_id_idx', 'parties_pk']::text[],
    'exact index inventory without duplicate access paths'
);

SELECT is(
    (SELECT jsonb_agg(jsonb_build_array(
        index_relation.relname::text,
           ARRAY(SELECT attribute.attname::text
                 FROM unnest(index_definition.indkey) WITH ORDINALITY AS key_column(attnum, position)
                 JOIN pg_attribute attribute
                   ON attribute.attrelid = index_definition.indrelid
                  AND attribute.attnum = key_column.attnum
                 ORDER BY key_column.position),
           access_method.amname::text, index_definition.indisunique, index_definition.indisprimary,
           index_definition.indisvalid, index_definition.indisready,
           pg_get_expr(index_definition.indpred, index_definition.indrelid)
    ) ORDER BY index_relation.relname)
    FROM pg_index index_definition
    JOIN pg_class index_relation ON index_relation.oid = index_definition.indexrelid
    JOIN pg_am access_method ON access_method.oid = index_relation.relam
    WHERE index_definition.indrelid = 'public.parties'::regclass),
    '[["parties_country_id_idx",["country_id"],"btree",false,false,true,true,null],["parties_pk",["party_id"],"btree",true,true,true,true,null]]'::jsonb,
    'indexes have exact ordered keys, uniqueness, ready valid B-tree state and no predicates'
);

SELECT is(
    (SELECT count(*) FROM pg_trigger WHERE tgrelid = 'public.parties'::regclass AND NOT tgisinternal),
    0::bigint, 'no user trigger adds behaviour to the table'
);

-- ---------------------------------------------------------------------------
-- Scenario: The Country FK has the declared endpoint and immediate NO ACTION behaviour.
-- Setup:    Inspect referencing and referenced columns and FK action flags.
-- Expected: The named FK references public.countries.country_id without deferred enforcement.
-- ---------------------------------------------------------------------------

SELECT is(
    (SELECT jsonb_agg(jsonb_build_array(
        constraint_definition.conname::text,
           ARRAY(SELECT attribute.attname::text
                 FROM unnest(constraint_definition.conkey) WITH ORDINALITY AS key_column(attnum, position)
                 JOIN pg_attribute attribute
                   ON attribute.attrelid = constraint_definition.conrelid
                  AND attribute.attnum = key_column.attnum
                 ORDER BY key_column.position),
           parent_namespace.nspname::text, parent_relation.relname::text,
           ARRAY(SELECT attribute.attname::text
                 FROM unnest(constraint_definition.confkey) WITH ORDINALITY AS key_column(attnum, position)
                 JOIN pg_attribute attribute
                   ON attribute.attrelid = constraint_definition.confrelid
                  AND attribute.attnum = key_column.attnum
                 ORDER BY key_column.position),
           constraint_definition.confupdtype::text, constraint_definition.confdeltype::text,
           constraint_definition.confmatchtype::text, constraint_definition.condeferrable,
           constraint_definition.condeferred, constraint_definition.convalidated
    ) ORDER BY constraint_definition.conname)
    FROM pg_constraint constraint_definition
    JOIN pg_class parent_relation ON parent_relation.oid = constraint_definition.confrelid
    JOIN pg_namespace parent_namespace ON parent_namespace.oid = parent_relation.relnamespace
    WHERE constraint_definition.conrelid = 'public.parties'::regclass
      AND constraint_definition.contype = 'f'),
    '[["parties_country_id_fk",["country_id"],"public","countries",["country_id"],"a","a","s",false,false,true]]'::jsonb,
    'Country FK endpoint and immediate NO ACTION properties match the contract'
);

-- ---------------------------------------------------------------------------
-- Scenario: Identifiers use an owned BIGINT sequence and only the ID has a default.
-- Setup:    Inspect sequence configuration, dependency, nextval expression and identity flags.
-- Expected: START 1, INCREMENT 1, CACHE 1 and NO CYCLE are retained; no other default is added.
-- ---------------------------------------------------------------------------

SELECT has_sequence('public', 'party_id_seq', 'public.party_id_seq exists');

SELECT is(pg_get_serial_sequence('public.parties', 'party_id'),
          'public.party_id_seq', 'the identifier sequence is owned by the identifier column');

SELECT is(
    (SELECT seqtypid::regtype::text || ':' || seqstart || ':' || seqincrement || ':' || seqcache || ':' || seqcycle
     FROM pg_sequence WHERE seqrelid = 'public.party_id_seq'::regclass),
    'bigint:1:1:1:false', 'exact BIGINT sequence start, increment, cache and no-cycle contract'
);

SELECT is(
    (SELECT pg_get_expr(adbin, adrelid) FROM pg_attrdef
     WHERE adrelid = 'public.parties'::regclass
       AND adnum = (SELECT attnum FROM pg_attribute
                    WHERE attrelid = 'public.parties'::regclass AND attname = 'party_id')),
    'nextval(''party_id_seq''::regclass)', 'the identifier default calls its exact sequence'
);

SELECT ok(
    EXISTS (SELECT 1 FROM pg_attrdef column_default
            JOIN pg_depend dependency ON dependency.classid = 'pg_attrdef'::regclass
             AND dependency.objid = column_default.oid AND dependency.refclassid = 'pg_class'::regclass
             AND dependency.refobjid = 'public.party_id_seq'::regclass
            WHERE column_default.adrelid = 'public.parties'::regclass
              AND column_default.adnum = (SELECT attnum FROM pg_attribute
                  WHERE attrelid = 'public.parties'::regclass AND attname = 'party_id')),
    'identifier default depends on its owned sequence'
);

SELECT ok(
    EXISTS (SELECT 1 FROM pg_depend dependency
            WHERE dependency.classid = 'pg_class'::regclass
              AND dependency.objid = 'public.party_id_seq'::regclass
              AND dependency.refclassid = 'pg_class'::regclass
              AND dependency.refobjid = 'public.parties'::regclass
              AND dependency.refobjsubid = (SELECT attnum FROM pg_attribute
                  WHERE attrelid = 'public.parties'::regclass AND attname = 'party_id')
              AND dependency.deptype = 'a'),
    'the sequence has the explicit OWNED BY column dependency'
);

SELECT is((SELECT count(*) FROM pg_attrdef WHERE adrelid = 'public.parties'::regclass),
          1::bigint, 'only the identifier has a database default');

SELECT is(
    (SELECT count(*) FROM pg_attribute
     WHERE attrelid = 'public.parties'::regclass AND attnum > 0 AND NOT attisdropped AND attidentity <> ''),
    0::bigint, 'no identity column replaces the explicit owned sequence'
);

-- ---------------------------------------------------------------------------
-- Scenario: A minimal source-valid row is accepted with a generated identifier.
-- Setup:    Insert only mandatory values and capture the returned ID.
-- Expected: The row supports isolated NULL, boundary and integrity checks.
-- ---------------------------------------------------------------------------

SELECT lives_ok(
    $sql$WITH inserted AS (
        INSERT INTO public.parties (address_line_1, restrict_personal_information, country_id)
        SELECT 'Synthetic Address', FALSE, country_id FROM cv_reference
        RETURNING party_id
    )
    INSERT INTO cv_subject SELECT party_id FROM inserted$sql$,
    'a minimal source-valid row is inserted with its generated ID captured'
);

SELECT ok((SELECT id IS NOT NULL FROM cv_subject), 'the minimal row receives a non-null generated identifier');

-- ---------------------------------------------------------------------------
-- Scenario: Each required and optional column follows its declared NULL contract.
-- Setup:    Update the captured valid row to NULL one column at a time.
-- Expected: Required fields raise 23502; every nullable field accepts NULL.
-- ---------------------------------------------------------------------------

SELECT throws_ok(
    $sql$UPDATE public.parties SET party_id = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '23502', NULL, 'party_id rejects NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET organisation = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'organisation accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET organisation_name = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'organisation_name accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET foreign_authority_reference = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'foreign_authority_reference accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET surname = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'surname accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET forenames = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'forenames accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET title = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'title accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET birth_date = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'birth_date accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET national_insurance_number = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'national_insurance_number accepts NULL'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET address_line_1 = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '23502', NULL, 'address_line_1 rejects NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_2 = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_2 accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_3 = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_3 accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_4 = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_4 accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_5 = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_5 accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET postcode = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'postcode accepts NULL'
);

\if :cv_expanded
SELECT lives_ok(
    $sql$UPDATE public.parties SET telephone_home = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'telephone_home accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET telephone_business = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'telephone_business accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET telephone_mobile = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'telephone_mobile accepts NULL'
);
\endif

SELECT lives_ok(
    $sql$UPDATE public.parties SET email_1 = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'email_1 accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET email_2 = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'email_2 accepts NULL'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET restrict_personal_information = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '23502', NULL, 'restrict_personal_information rejects NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET restriction_reason = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'restriction_reason accepts NULL'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET country_id = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '23502', NULL, 'country_id rejects NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET account_type = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'account_type accepts NULL'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET last_changed_date = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'last_changed_date accepts NULL'
);

-- ---------------------------------------------------------------------------
-- Scenario: Every bounded text field accepts its limit and rejects one extra character.
-- Setup:    Update the captured row at each promoted VARCHAR boundary.
-- Expected: n characters succeed; n+1 raises native SQLSTATE 22001.
-- ---------------------------------------------------------------------------

SELECT lives_ok(
    $sql$UPDATE public.parties SET organisation_name = repeat('X', 80)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'organisation_name accepts 80 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET organisation_name = repeat('X', 81)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'organisation_name rejects 81 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET surname = repeat('X', 50)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'surname accepts 50 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET surname = repeat('X', 51)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'surname rejects 51 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET forenames = repeat('X', 50)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'forenames accepts 50 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET forenames = repeat('X', 51)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'forenames rejects 51 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET title = repeat('X', 20)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'title accepts 20 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET title = repeat('X', 21)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'title rejects 21 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET national_insurance_number = repeat('X', 10)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'national_insurance_number accepts 10 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET national_insurance_number = repeat('X', 11)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'national_insurance_number rejects 11 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_1 = repeat('X', 35)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_1 accepts 35 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET address_line_1 = repeat('X', 36)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'address_line_1 rejects 36 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_2 = repeat('X', 35)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_2 accepts 35 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET address_line_2 = repeat('X', 36)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'address_line_2 rejects 36 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_3 = repeat('X', 35)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_3 accepts 35 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET address_line_3 = repeat('X', 36)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'address_line_3 rejects 36 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_4 = repeat('X', 35)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_4 accepts 35 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET address_line_4 = repeat('X', 36)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'address_line_4 rejects 36 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET address_line_5 = repeat('X', 35)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'address_line_5 accepts 35 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET address_line_5 = repeat('X', 36)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'address_line_5 rejects 36 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET postcode = repeat('X', 10)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'postcode accepts 10 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET postcode = repeat('X', 11)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'postcode rejects 11 characters'
);

\if :cv_expanded
SELECT lives_ok(
    $sql$UPDATE public.parties SET telephone_home = repeat('X', 35)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'telephone_home accepts 35 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET telephone_home = repeat('X', 36)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'telephone_home rejects 36 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET telephone_business = repeat('X', 35)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'telephone_business accepts 35 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET telephone_business = repeat('X', 36)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'telephone_business rejects 36 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET telephone_mobile = repeat('X', 35)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'telephone_mobile accepts 35 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET telephone_mobile = repeat('X', 36)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'telephone_mobile rejects 36 characters'
);
\endif

SELECT lives_ok(
    $sql$UPDATE public.parties SET email_1 = repeat('X', 80)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'email_1 accepts 80 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET email_1 = repeat('X', 81)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'email_1 rejects 81 characters'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET email_2 = repeat('X', 80)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'email_2 accepts 80 characters'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET email_2 = repeat('X', 81)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'email_2 rejects 81 characters'
);

-- ---------------------------------------------------------------------------
-- Scenario: Primary keys reject a second row with the captured identifier.
-- Setup:    Attempt an otherwise-valid insert using the minimal row ID.
-- Expected: A duplicate primary key raises SQLSTATE 23505.
-- ---------------------------------------------------------------------------

SELECT throws_ok(
    $sql$INSERT INTO public.parties (party_id, address_line_1, restrict_personal_information, country_id)
        SELECT id, 'Synthetic duplicate', FALSE, country_id FROM cv_subject CROSS JOIN cv_reference$sql$,
    '23505', NULL, 'duplicate party_id is rejected'
);

-- ---------------------------------------------------------------------------
-- Scenario: Only valid supplied Country references are accepted.
-- Setup:    Assert the missing key is absent, then update the captured row to it.
-- Expected: A nonexistent Country raises 23503; an existing reference succeeds.
-- ---------------------------------------------------------------------------

SELECT is((SELECT count(*) FROM public.countries WHERE country_id = -20654),
          0::bigint, 'the missing Country fixture key is absent');

SELECT lives_ok(
    $sql$UPDATE public.parties SET country_id = (SELECT country_id FROM cv_reference)
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'an existing Country reference is accepted'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET country_id = -20654
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '23503', NULL, 'a missing Country reference is rejected'
);

-- ---------------------------------------------------------------------------
-- Scenario: A referenced synthetic Country cannot be deleted.
-- Setup:    Create one dedicated Country and a child that refers only to that parent.
-- Expected: The object's own Country FK raises 23503 without relying on other reference relationships.
-- ---------------------------------------------------------------------------

SELECT lives_ok(
    $sql$INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
        VALUES (-10654, 31554, 'Synthetic parties Country', DATE '2026-01-01', TRUE)$sql$,
    'a dedicated synthetic Country is inserted without changing existing rows'
);

SELECT lives_ok(
    $sql$WITH inserted AS (
        INSERT INTO public.parties (address_line_1, restrict_personal_information, country_id)
        VALUES ('Synthetic Country relationship', FALSE, -10654)
        RETURNING party_id
    )
    INSERT INTO cv_created (id, scenario) SELECT party_id, 'country-child' FROM inserted$sql$,
    'a Party references the dedicated synthetic Country'
);

SELECT throws_ok(
    $sql$DELETE FROM public.countries WHERE country_id = -10654$sql$,
    '23503', NULL, 'deleting the dedicated referenced Country is rejected'
);

-- ---------------------------------------------------------------------------
-- Scenario: Every Party account-type label is usable and unsupported labels fail.
-- Setup:    Inspect enum labels in order, cast each approved value and assign both to the valid row.
-- Expected: Only Respondent and Minor Creditor are accepted; an unsupported label raises 22P02.
-- ---------------------------------------------------------------------------

SELECT is(
    (SELECT array_agg(enumlabel::text ORDER BY enumsortorder) FROM pg_enum
     WHERE enumtypid = 'public.t_party_account_type_enum'::regtype),
    ARRAY['Respondent', 'Minor Creditor']::text[], 'exact Party account-type enum labels in source order'
);

SELECT lives_ok(
    $sql$SELECT 'Respondent'::public.t_party_account_type_enum$sql$,
    'Respondent casts to the Party account-type enum'
);

SELECT lives_ok(
    $sql$SELECT 'Minor Creditor'::public.t_party_account_type_enum$sql$,
    'Minor Creditor casts to the Party account-type enum'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET account_type = 'Respondent'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'a Party accepts Respondent account_type'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET account_type = 'Minor Creditor'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'a Party accepts Minor Creditor account_type'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET account_type = 'Unsupported'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22P02', NULL, 'unsupported Party account_type is rejected'
);

-- ---------------------------------------------------------------------------
-- Scenario: People, organisations and unspecified identity fields use the nullable contract.
-- Setup:    Insert a person and organisation; exercise mixed fields on the captured minimal row.
-- Expected: All are accepted without a person/organisation pairing CHECK.
-- ---------------------------------------------------------------------------

SELECT lives_ok(
    $sql$WITH inserted AS (
        INSERT INTO public.parties (organisation, surname, forenames, address_line_1,
                                    restrict_personal_information, country_id, account_type)
        SELECT FALSE, 'Synthetic surname', 'Synthetic forenames', 'Synthetic person address',
               FALSE, country_id, 'Respondent' FROM cv_reference
        RETURNING party_id
    )
    INSERT INTO cv_created (id, scenario) SELECT party_id, 'person' FROM inserted$sql$,
    'a person row with surname and forenames is accepted'
);

SELECT lives_ok(
    $sql$WITH inserted AS (
        INSERT INTO public.parties (organisation, organisation_name, address_line_1,
                                    restrict_personal_information, country_id, account_type)
        SELECT TRUE, 'Synthetic organisation', 'Synthetic organisation address',
               TRUE, country_id, 'Minor Creditor' FROM cv_reference
        RETURNING party_id
    )
    INSERT INTO cv_created (id, scenario) SELECT party_id, 'organisation' FROM inserted$sql$,
    'an organisation row with organisation_name is accepted'
);

SELECT lives_ok(
    $sql$UPDATE public.parties SET organisation = TRUE, surname = 'Synthetic mixed surname', forenames = 'Synthetic mixed forenames', organisation_name = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'mixed or absent person/organisation fields are accepted without a pairing CHECK'
);

-- ---------------------------------------------------------------------------
-- Scenario: The restriction flag and optional reason are independent database fields.
-- Setup:    Set TRUE without a reason and FALSE with a supplied reason on the same valid row.
-- Expected: Both values persist; the table adds no reason-completeness CHECK.
-- ---------------------------------------------------------------------------

SELECT lives_ok(
    $sql$UPDATE public.parties SET restrict_personal_information = TRUE, restriction_reason = NULL
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'TRUE restriction flag accepts a NULL reason'
);

SELECT results_eq($actual$SELECT restrict_personal_information, restriction_reason FROM public.parties
                   WHERE party_id = (SELECT id FROM cv_subject)$actual$,
                  $expected$VALUES (true, NULL::text)$expected$, 'TRUE flag and NULL reason persist');

SELECT lives_ok(
    $sql$UPDATE public.parties SET restrict_personal_information = FALSE, restriction_reason = 'Synthetic optional reason'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'FALSE restriction flag accepts a supplied reason'
);

SELECT results_eq($actual$SELECT restrict_personal_information, restriction_reason FROM public.parties
                   WHERE party_id = (SELECT id FROM cv_subject)$actual$,
                  $expected$VALUES (false, 'Synthetic optional reason'::text)$expected$, 'FALSE flag and optional reason persist');

-- ---------------------------------------------------------------------------
-- Scenario: Dates and timestamp values are stored under the UTC convention.
-- Setup:    Supply a DATE and TIMESTAMP without time zone, then try malformed typed values.
-- Expected: Stored values are unchanged; malformed inputs raise native 22007.
-- ---------------------------------------------------------------------------

SELECT lives_ok(
    $sql$UPDATE public.parties SET birth_date = DATE '2000-01-02', last_changed_date = TIMESTAMP '2026-10-03 12:34:56.123456'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    'valid DATE and UTC timestamp values are accepted'
);

SELECT results_eq($actual$SELECT birth_date, last_changed_date FROM public.parties
                   WHERE party_id = (SELECT id FROM cv_subject)$actual$,
                  $expected$VALUES (DATE '2000-01-02', TIMESTAMP '2026-10-03 12:34:56.123456')$expected$,
                  'date and timestamp values persist unchanged without timezone conversion');

SELECT throws_ok(
    $sql$UPDATE public.parties SET birth_date = 'not-a-date'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22007', NULL, 'malformed birth_date is rejected'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET last_changed_date = 'not-a-timestamp'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22007', NULL, 'malformed last_changed_date is rejected'
);

-- ---------------------------------------------------------------------------
-- Scenario: Native BIGINT and BOOLEAN types reject unrepresentable or malformed inputs.
-- Setup:    Update the isolated row with overflow IDs and invalid boolean input.
-- Expected: BIGINT overflow raises 22003; malformed boolean raises 22P02.
-- ---------------------------------------------------------------------------

SELECT throws_ok(
    $sql$UPDATE public.parties SET party_id = 9223372036854775808
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22003', NULL, 'party_id outside BIGINT range is rejected'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET country_id = 9223372036854775808
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22003', NULL, 'country_id outside BIGINT range is rejected'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET organisation = 'not-a-boolean'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22P02', NULL, 'malformed organisation boolean is rejected'
);

SELECT throws_ok(
    $sql$UPDATE public.parties SET restrict_personal_information = 'not-a-boolean'
        WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22P02', NULL, 'malformed restriction boolean is rejected'
);

-- ---------------------------------------------------------------------------
-- Scenario: Every captured insertion receives a distinct generated Party ID.
-- Setup:    Compare the minimal, person, organisation and dedicated-Country child IDs.
-- Expected: Four non-null generated IDs are distinct; sequence gaps are permitted.
-- ---------------------------------------------------------------------------

SELECT ok(
    (SELECT count(*) = 4 AND count(DISTINCT id) = 4 AND bool_and(id IS NOT NULL)
     FROM (SELECT id FROM cv_subject UNION ALL SELECT id FROM cv_created) generated),
    'all four inserted Parties have distinct non-null generated identifiers'
);

-- -----------------------------------------------------------------------------
-- Scenario: Each new telephone field accepts NULL and exactly 35 characters.
-- Setup: Use the existing subject and save the complete country-child Party as an unrelated control.
-- Expected: Every update returns the exact stored value for the target ID.
-- -----------------------------------------------------------------------------
CREATE TEMP TABLE cv_phone_control AS
SELECT p.party_id, row_to_json(p)::text AS original
FROM public.parties p JOIN cv_created c ON c.id = p.party_id
WHERE c.scenario = 'country-child';

UPDATE public.parties SET main_telephone_number = 'initial main', other_telephone_number = 'initial other'
WHERE party_id = (SELECT id FROM cv_subject);

WITH changed AS (
    UPDATE public.parties SET main_telephone_number = NULL
    WHERE party_id = (SELECT id FROM cv_subject)
    RETURNING main_telephone_number
)
SELECT is((SELECT array_agg(main_telephone_number::text) FROM changed), ARRAY[NULL::text],
          'main_telephone_number accepts explicit NULL');

WITH changed AS (
    UPDATE public.parties SET main_telephone_number = repeat('M', 35)
    WHERE party_id = (SELECT id FROM cv_subject)
    RETURNING main_telephone_number
)
SELECT is((SELECT array_agg(main_telephone_number::text) FROM changed), ARRAY[repeat('M', 35)],
          'main_telephone_number stores all 35 characters');

WITH changed AS (
    UPDATE public.parties SET other_telephone_number = NULL
    WHERE party_id = (SELECT id FROM cv_subject)
    RETURNING other_telephone_number
)
SELECT is((SELECT array_agg(other_telephone_number::text) FROM changed), ARRAY[NULL::text],
          'other_telephone_number accepts explicit NULL');

WITH changed AS (
    UPDATE public.parties SET other_telephone_number = repeat('O', 35)
    WHERE party_id = (SELECT id FROM cv_subject)
    RETURNING other_telephone_number
)
SELECT is((SELECT array_agg(other_telephone_number::text) FROM changed), ARRAY[repeat('O', 35)],
          'other_telephone_number stores all 35 characters');

-- -----------------------------------------------------------------------------
-- Scenario: Reject overlength numbers without changing either Party.
-- Setup: The subject now has two different 35-character values and the control snapshot predates all writes.
-- Expected: Each 36-character assignment raises 22001 and preserves both values and the unrelated row.
-- -----------------------------------------------------------------------------
SELECT throws_ok(
    $sql$UPDATE public.parties SET main_telephone_number = repeat('X', 36)
         WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'main_telephone_number rejects 36 characters'
);
SELECT is(
    (SELECT ARRAY[main_telephone_number::text, other_telephone_number::text]
     FROM public.parties WHERE party_id = (SELECT id FROM cv_subject)),
    ARRAY[repeat('M', 35), repeat('O', 35)], 'rejected main_telephone_number preserves both values'
);
SELECT throws_ok(
    $sql$UPDATE public.parties SET other_telephone_number = repeat('X', 36)
         WHERE party_id = (SELECT id FROM cv_subject)$sql$,
    '22001', NULL, 'other_telephone_number rejects 36 characters'
);
SELECT is(
    (SELECT ARRAY[main_telephone_number::text, other_telephone_number::text]
     FROM public.parties WHERE party_id = (SELECT id FROM cv_subject)),
    ARRAY[repeat('M', 35), repeat('O', 35)], 'rejected other_telephone_number preserves both values'
);
SELECT is(
    (SELECT count(*) FROM public.parties p JOIN cv_phone_control c USING (party_id)
     WHERE row_to_json(p)::text = c.original),
    1::bigint, 'the unrelated Party retains its identifier and every stored value'
);

-- Scenario: The publication helper still writes one Party at each table boundary.
-- Setup: Select a uniquely resolving Country and pass distinct inputs.
-- Expected: The returned Party has the exact contact projection for this registration.
SELECT cjs_code AS call_code FROM public.countries GROUP BY cjs_code HAVING count(*) = 1
ORDER BY cjs_code LIMIT 1 \gset
CALL public.p_insert_parties(json_build_object('organisation',false,
    'individual_details',json_build_object('surname','Synthetic publication'),
    'address',json_build_object('address_line_1','Synthetic Road','cjs_code',:call_code),
    'contact_details',json_build_object('main_telephone_number','01632960001','other_telephone_number','01632960002')),
    'Respondent',NULL) \gset
\if :cv_expanded
SELECT is((SELECT ARRAY[telephone_home,telephone_business,telephone_mobile,
                       main_telephone_number,other_telephone_number]::text[]
           FROM public.parties WHERE party_id = :po_party_id),
          ARRAY['01632960001',NULL,'01632960002',NULL,NULL]::text[], 'expanded table supports old writer');
\else
SELECT is((SELECT ARRAY[main_telephone_number,other_telephone_number]::text[]
           FROM public.parties WHERE party_id = :po_party_id),
          ARRAY['01632960001','01632960002'], 'final table supports switched writer');
\endif
\endif

SELECT * FROM finish();
ROLLBACK;
