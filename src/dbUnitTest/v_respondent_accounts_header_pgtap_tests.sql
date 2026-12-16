/**
 * OPAL Program
 *
 * MODULE      : v_respondent_accounts_header_pgtap_tests.sql
 * DESCRIPTION : Verify the Respondent header projection and selected account values.
 *
 * CHANGE HISTORY:
 * Date        Author            Ticket        Nature of Change
 * ----------  ----------------  ------------  ----------------------------------------
 * 16/12/2026  Kamil Abdulsalam  PO-11817      Initial pgTAP test suite.
 */
-- OPAL-DB-UPGRADE {"id":"respondent_accounts_header.create","candidate":"ddl/V1_86__create_v_respondent_accounts_header.sql","scope":"both","data":"migration-created-only","inputs":["src/main/resources/db/migration/ddl/V1_2__create_countries_table.sql","src/main/resources/db/migration/ddl/V1_6__create_business_units_table.sql","src/main/resources/db/migration/ddl/V1_9__create_major_creditors_table.sql","src/main/resources/db/migration/ddl/V1_11__create_maintenance_applications_table.sql","src/main/resources/db/migration/ddl/V1_14__create_draft_casefiles_table.sql","src/main/resources/db/migration/ddl/V1_20__create_parties_table.sql","src/main/resources/db/migration/ddl/V1_21__create_debtor_detail_table.sql","src/main/resources/db/migration/ddl/V1_26__create_respondent_accounts_table.sql","src/main/resources/db/migration/ddl/V1_27__create_creditor_accounts_table.sql","src/main/resources/db/migration/ddl/V1_28__create_respondent_account_parties_table.sql","src/main/resources/db/migration/ddl/V1_69__add_respondent_account_parties_applicant_unique_index.sql","src/main/resources/db/migration/ddl/V1_77__allow_null_respondent_accounts_casefile_type.sql"],"contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_respondent_accounts_header"}],"replaced":[]},"preserve":{"rows":["public.respondent_accounts","public.respondent_account_parties","public.parties","public.business_units"],"tables":["public.respondent_accounts","public.respondent_account_parties","public.parties","public.business_units"],"routines":[],"enums":["public.t_casefile_type_enum","public.t_da_account_status_enum","public.t_association_type_enum"],"sequences":["public.respondent_account_id_seq","public.respondent_account_party_id_seq","public.party_id_seq"]},"assertion":"respondent_accounts_header.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;
SET LOCAL TIME ZONE 'UTC';

SELECT plan(8);

-- Scenario: The header has a stable, source-typed contract for the Maintenance reader.
-- Setup: Inspect the view before loading fixtures.
-- Expected: An ordinary documented view with exactly the ordered columns below, all default-free.
SELECT has_view('public', 'v_respondent_accounts_header', 'Respondent account header view exists');
SELECT is((SELECT relkind::text FROM pg_class WHERE oid = 'public.v_respondent_accounts_header'::regclass),
          'v', 'header is an ordinary view');
SELECT is(obj_description('public.v_respondent_accounts_header'::regclass, 'pg_class'),
          'Published Respondent account header with its Respondent party, owning Business Unit, stored balance and arrears.',
          'view comment documents the source of header data');

SELECT is((
    SELECT array_agg(attname || ' ' || format_type(atttypid, atttypmod)
                     || CASE WHEN atthasdef THEN ' DEFAULT' ELSE '' END ORDER BY attnum)
    FROM pg_attribute
    WHERE attrelid = 'public.v_respondent_accounts_header'::regclass AND attnum > 0 AND NOT attisdropped
), ARRAY[
    'respondent_account_id bigint', 'account_number character varying(20)', 'version_number bigint',
    'casefile_type t_casefile_type_enum', 'account_status t_da_account_status_enum',
    'party_id bigint', 'title character varying(20)', 'forenames character varying(50)',
    'surname character varying(50)', 'birth_date date', 'business_unit_id smallint',
    'business_unit_code character varying(4)', 'account_balance numeric', 'total_arrears numeric'
], 'exact column names, order, types and defaults, including birth date and no calculated age');

-- Scenario: Retrieve one published account by its ID.
-- Setup: Two accounts have different owners, people and finances. An Applicant target
-- has the same numerical ID as another Respondent party. All fixture IDs are explicit.
-- Expected: Each lookup returns exactly one row for the right person and Business Unit.
INSERT INTO public.countries (
    country_id,
    cjs_code,
    country_name,
    date_used_from,
    active
) VALUES (
    -18301,
    1817,
    'Synthetic country',
    DATE '2026-01-01',
    true
);

INSERT INTO public.maintenance_applications (
    application_id,
    application_code,
    application_title,
    application_group,
    active,
    date_used_from
) VALUES (
    -1817,
    'SYN11817',
    'Synthetic application',
    'Synthetic',
    true,
    DATE '2026-01-01'
);

INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    welsh_language
) VALUES (
    31817,
    'H17A',
    'Synthetic unit A',
    'Area',
    false
), (
    31818,
    'H17B',
    'Synthetic unit B',
    'Area',
    false
);

INSERT INTO public.parties (
    party_id,
    account_type,
    title,
    forenames,
    surname,
    birth_date,
    address_line_1,
    restrict_personal_information,
    country_id
) VALUES (
    -18201,
    'Respondent',
    'Mx',
    'Alpha',
    'Fixture',
    DATE '1986-05-04',
    'Synthetic address A',
    false,
    -18301
), (
    -18202,
    'Respondent',
    NULL,
    'Beta',
    'Example',
    NULL,
    'Synthetic address B',
    false,
    -18301
), (
    -18203,
    'Minor Creditor',
    NULL,
    'Gamma',
    'Synthetic',
    NULL,
    'Synthetic address C',
    false,
    -18301
);

INSERT INTO public.respondent_accounts (
    respondent_account_id,
    account_number,
    version_number,
    business_unit_id,
    application_id,
    casefile_type,
    account_status,
    account_balance,
    total_arrears,
    orders_balance,
    orders_amount,
    payment_period,
    last_movement_date,
    date_arrears_last_updated,
    allow_cheques,
    cheque_clearance_period,
    credit_trans_clearance_period,
    interest_flag,
    indexation,
    payment_arrangement
) VALUES (
    -18101,
    'HEADER-A',
    3,
    31817,
    -1817,
    NULL,
    'L',
    12.34,
    56.78,
    10,
    11,
    'Monthly',
    TIMESTAMP '2026-12-01 12:00:00',
    TIMESTAMP '2026-12-01 12:00:00',
    true,
    10,
    0,
    false,
    'None',
    'Court'
), (
    -18102,
    'HEADER-B',
    9,
    31818,
    -1817,
    'REMO Out',
    'C',
    0,
    7.891,
    50,
    55,
    'Weekly',
    TIMESTAMP '2026-12-01 12:00:00',
    TIMESTAMP '2026-12-01 12:00:00',
    true,
    10,
    0,
    false,
    'None',
    'Court'
);

INSERT INTO public.creditor_accounts (
    creditor_account_id,
    business_unit_id,
    account_number,
    creditor_account_type,
    minor_creditor_party_id,
    from_suspense,
    hold_payout,
    pay_by_bacs
) VALUES (
    -18202,
    31817,
    'HEADER-C',
    'MN',
    -18203,
    false,
    false,
    false
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    association_type,
    associated_account_id
) VALUES (
    -18401,
    -18101,
    'Respondent',
    -18201
), (
    -18402,
    -18102,
    'Respondent',
    -18202
), (
    -18403,
    -18101,
    'Applicant',
    -18202
);

-- Independent expected rows include SQL nulls, raw enum codes and the exact stored amounts.
CREATE TEMP TABLE expected_header (account_id bigint PRIMARY KEY, header jsonb) ON COMMIT DROP;
INSERT INTO expected_header (account_id, header) VALUES
    (-18101, '{"respondent_account_id":-18101,"account_number":"HEADER-A","version_number":3,
           "casefile_type":null,"account_status":"L","party_id":-18201,"title":"Mx",
           "forenames":"Alpha","surname":"Fixture","birth_date":"1986-05-04",
           "business_unit_id":31817,"business_unit_code":"H17A","account_balance":12.34,"total_arrears":56.78}'),
    (-18102, '{"respondent_account_id":-18102,"account_number":"HEADER-B","version_number":9,
           "casefile_type":"REMO Out","account_status":"C","party_id":-18202,"title":null,
           "forenames":"Beta","surname":"Example","birth_date":null,
           "business_unit_id":31818,"business_unit_code":"H17B","account_balance":0,"total_arrears":7.891}');

SELECT results_eq(
    $$SELECT to_jsonb(h) FROM public.v_respondent_accounts_header AS h WHERE respondent_account_id = -18101$$,
    $$SELECT header FROM expected_header WHERE account_id = -18101$$,
    'account A keeps its own header with a null case type and no optional records');

SELECT results_eq(
    $$SELECT to_jsonb(h) FROM public.v_respondent_accounts_header AS h WHERE respondent_account_id = -18102$$,
    $$SELECT header FROM expected_header WHERE account_id = -18102$$,
    'account B keeps its own party, null birth date, zero balance and fractional arrears');

SELECT is_empty($$SELECT 1 FROM public.v_respondent_accounts_header WHERE respondent_account_id = -18199$$,
                'unknown account has no header');

-- Scenario: Optional details may later be linked to the same account.
-- Setup: Attach debtor detail and a real Central Authority relationship to A.
-- Expected: Its entire header and row count remain identical.
INSERT INTO public.debtor_detail (
    debtor_detail_id,
    other_personal_information
) VALUES (
    -18501,
    'Synthetic debtor detail'
);

UPDATE public.respondent_accounts SET debtor_detail_id = -18501 WHERE respondent_account_id = -18101;

INSERT INTO public.major_creditors (
    major_creditor_id,
    business_unit_id,
    major_creditor_code,
    name,
    address_line_1,
    active,
    central_authority
) VALUES (
    -18601,
    31817,
    'H17C',
    'Synthetic authority',
    'Synthetic address',
    true,
    true
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    association_type,
    associated_account_id
) VALUES (
    -18404,
    -18101,
    'Central Authority',
    -18601
);

SELECT results_eq(
    $$SELECT to_jsonb(h) FROM public.v_respondent_accounts_header AS h WHERE respondent_account_id = -18101$$,
    $$SELECT header FROM expected_header WHERE account_id = -18101$$,
    'optional debtor and authority preserve the same single header');

SELECT * FROM finish();
ROLLBACK;
