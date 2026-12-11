/**
 * OPAL Program
 *
 * MODULE      : v_search_respondent_accounts_pgtap_tests.sql
 * DESCRIPTION : Verify the RM Search Respondent case view.
 *
 * CHANGE HISTORY:
 * Date        Author                Ticket        Nature of Change
 * ----------  --------------------  ------------  ----------------------------------------
 * 10/12/2026  Senna Semakula-Buuza   PO-12574      Add the initial view test suite.
 */
-- OPAL-DB-UPGRADE {"id":"search_respondent_accounts.create","candidate":"ddl/V1_72__create_v_search_respondent_accounts.sql","scope":"both","data":"migration-created-only","inputs":["src/main/resources/db/migration/ddl/V1_2__create_countries_table.sql","src/main/resources/db/migration/ddl/V1_6__create_business_units_table.sql","src/main/resources/db/migration/ddl/V1_9__create_major_creditors_table.sql","src/main/resources/db/migration/ddl/V1_11__create_maintenance_applications_table.sql","src/main/resources/db/migration/ddl/V1_14__create_draft_casefiles_table.sql","src/main/resources/db/migration/ddl/V1_20__create_parties_table.sql","src/main/resources/db/migration/ddl/V1_26__create_respondent_accounts_table.sql","src/main/resources/db/migration/ddl/V1_27__create_creditor_accounts_table.sql","src/main/resources/db/migration/ddl/V1_28__create_respondent_account_parties_table.sql"],"contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_search_respondent_accounts"}],"replaced":[]},"preserve":{"rows":["public.parties","public.respondent_accounts","public.creditor_accounts","public.respondent_account_parties"],"tables":["public.parties","public.respondent_accounts","public.creditor_accounts","public.respondent_account_parties"],"routines":[],"enums":["public.t_da_account_status_enum","public.t_association_type_enum","public.t_creditor_account_type_enum","public.t_party_account_type_enum"],"sequences":["public.party_id_seq","public.respondent_account_id_seq","public.creditor_account_id_seq","public.respondent_account_party_id_seq"]},"assertion":"search_respondent_accounts.current"}}
\set ON_ERROR_STOP 1
\if :{?opal_assertion_group}
\else
    \set opal_assertion_group search_respondent_accounts.current
\endif
SELECT :'opal_assertion_group' = 'search_respondent_accounts.current' AS supported_group \gset
\if :supported_group
\else
    DO $group$ BEGIN RAISE EXCEPTION 'Unknown Search Respondent accounts assertion group'; END; $group$;
\endif

BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SELECT plan(11);

-- -----------------------------------------------------------------------------
-- Scenario: The migrated view exposes the agreed service projection.
-- Setup: Flyway creates the view as the database migration role.
-- Expected: The ordinary view has the exact column contract and default access settings.
-- -----------------------------------------------------------------------------
SELECT has_view('public', 'v_search_respondent_accounts', 'RM Search Respondent accounts view exists');
-- PostgreSQL stores varchar typmods as the declared width plus four bytes.
SELECT results_eq(
    $$SELECT attname::text COLLATE "default", atttypid, atttypmod
        FROM pg_catalog.pg_attribute
       WHERE attrelid = 'public.v_search_respondent_accounts'::regclass
         AND attnum > 0 AND NOT attisdropped
       ORDER BY attnum$$,
    $$VALUES ('respondent_account_id', 'bigint'::regtype::oid, -1),
             ('respondent_account_number', 'varchar'::regtype::oid, 24),
             ('business_unit_id', 'smallint'::regtype::oid, -1),
             ('account_status', 'public.t_da_account_status_enum'::regtype::oid, -1),
             ('total_arrears', 'numeric'::regtype::oid, -1),
             ('respondent_forenames', 'varchar'::regtype::oid, 54),
             ('respondent_surname', 'varchar'::regtype::oid, 54),
             ('respondent_birth_date', 'date'::regtype::oid, -1),
             ('respondent_postcode', 'varchar'::regtype::oid, 14),
             ('applicant_account_id', 'bigint'::regtype::oid, -1),
             ('applicant_account_number', 'varchar'::regtype::oid, 24),
             ('applicant_party_id', 'bigint'::regtype::oid, -1),
             ('applicant_organisation', 'boolean'::regtype::oid, -1),
             ('applicant_organisation_name', 'varchar'::regtype::oid, 84),
             ('applicant_forenames', 'varchar'::regtype::oid, 54),
             ('applicant_surname', 'varchar'::regtype::oid, 54),
             ('applicant_birth_date', 'date'::regtype::oid, -1),
             ('applicant_postcode', 'varchar'::regtype::oid, 14)$$,
    'exposes the ordered column names, native types and type modifiers');
SELECT is(
    (SELECT pg_get_userbyid(relowner)::text FROM pg_class
      WHERE oid = 'public.v_search_respondent_accounts'::regclass),
    current_user::text, 'the creating role owns the view in the disposable database');
SELECT ok(
    NOT EXISTS (
        SELECT 1
          FROM pg_class c
          CROSS JOIN LATERAL pg_options_to_table(c.reloptions) AS opt
         WHERE c.oid = 'public.v_search_respondent_accounts'::regclass
           AND opt.option_name = 'security_invoker' AND opt.option_value::boolean
    ), 'the view uses default owner privilege checks for the base relations');
SELECT ok(
    NOT EXISTS (
        SELECT 1
          FROM pg_class c
          CROSS JOIN LATERAL aclexplode(COALESCE(c.relacl, acldefault('r', c.relowner))) AS entry
         WHERE c.oid = 'public.v_search_respondent_accounts'::regclass
           AND entry.grantee = 0 AND entry.privilege_type = 'SELECT'
    ), 'the disposable database does not grant PUBLIC SELECT');
SELECT matches(
    obj_description('public.v_search_respondent_accounts'::regclass, 'pg_class'),
    'PO-12604', 'the view comment records the Applicant uniqueness dependency');
SELECT is(
    col_description('public.v_search_respondent_accounts'::regclass, 12),
    'Applicant party ID, null when no Applicant is linked or the creditor account has no party reference.',
    'the Applicant party ID comment explains both sources of null');

-- -----------------------------------------------------------------------------
-- Scenario: Read published case shapes across the typed association domains.
-- Setup: Insert synthetic accounts and parties with explicit keys. Native keys reject collisions.
-- Expected: Existing records, sequences and the provider procedures are unaffected.
-- -----------------------------------------------------------------------------
INSERT INTO public.countries (
    country_id,
    cjs_code,
    country_name,
    date_used_from,
    active
)
VALUES (
    -1257401,
    31274,
    'Synthetic Search country',
    DATE '2000-01-01',
    true
);

INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    welsh_language
)
VALUES (
    31274,
    'S574',
    'Synthetic Search unit',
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
)
VALUES (
    -31274,
    'S574',
    'Synthetic Search application',
    'Synthetic',
    true,
    DATE '2000-01-01'
);

INSERT INTO public.parties (
    party_id,
    organisation,
    organisation_name,
    forenames,
    surname,
    birth_date,
    postcode,
    address_line_1,
    restrict_personal_information,
    country_id,
    account_type
)
VALUES (
    -1257411,
    false,
    NULL,
    NULL,
    NULL,
    NULL,
    NULL,
    'Synthetic Road',
    false,
    -1257401,
    'Respondent'
), (
    -1257412,
    false,
    NULL,
    'Test R',
    'Anchor',
    DATE '1980-01-02',
    'ZZ1 1ZZ',
    'Synthetic Road',
    false,
    -1257401,
    'Respondent'
), (
    -1257413,
    false,
    NULL,
    'Test A',
    'Linked',
    DATE '1991-02-03',
    'ZZ2 2ZZ',
    'Synthetic Road',
    false,
    -1257401,
    'Minor Creditor'
), (
    -1257414,
    true,
    'Synthetic Applicant Ltd',
    NULL,
    NULL,
    NULL,
    'ZZ3 3ZZ',
    'Synthetic Road',
    false,
    -1257401,
    'Minor Creditor'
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
SELECT
    scenario.case_id,
    31274,
    scenario.account_number,
    -31274,
    25,
    30,
    40,
    'Monthly',
    scenario.arrears,
    scenario.status,
    TIMESTAMP '2026-01-01',
    TIMESTAMP '2026-01-01',
    false,
    0,
    0,
    'REMO In',
    false,
    'None',
    'Court',
    0
FROM (VALUES
    (-1257401::bigint, '00057401', 0::numeric, 'L'::public.t_da_account_status_enum),
    (-1257402, '00057402', 1.25, 'L'),
    (-1257403, '00057403', 12.345, 'C'),
    (-1257404, '00057404', 8.50, 'L'),
    (-1257405, '00057405', 2, 'C'),
    (-1257406, '00057406', 10, 'L')
) AS scenario(case_id, account_number, arrears, status);

INSERT INTO public.major_creditors (
    major_creditor_id,
    business_unit_id,
    major_creditor_code,
    name,
    address_line_1,
    active,
    central_authority
)
VALUES (
    -1257421,
    31274,
    'S574',
    'Synthetic Search authority',
    'Synthetic Road',
    true,
    true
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
)
VALUES (
    -1257421,
    31274,
    '00057421',
    'MN',
    -1257413,
    false,
    false,
    false
), (
    -1257422,
    31274,
    '00057422',
    'MN',
    -1257413,
    false,
    false,
    false
), (
    -1257423,
    31274,
    '00057423',
    'MN',
    -1257414,
    false,
    false,
    false
), (
    -1257424,
    31274,
    '00057424',
    'MN',
    NULL,
    false,
    false,
    false
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    associated_account_id,
    association_type
)
VALUES (
    -1257431,
    -1257401,
    -1257411,
    'Respondent'
), (
    -1257432,
    -1257402,
    -1257412,
    'Respondent'
), (
    -1257433,
    -1257403,
    -1257412,
    'Respondent'
), (
    -1257434,
    -1257404,
    -1257412,
    'Respondent'
), (
    -1257435,
    -1257405,
    -1257412,
    'Respondent'
), (
    -1257436,
    -1257402,
    -1257421,
    'Central Authority'
), (
    -1257437,
    -1257403,
    -1257422,
    'Applicant'
), (
    -1257438,
    -1257404,
    -1257423,
    'Applicant'
), (
    -1257439,
    -1257405,
    -1257424,
    'Applicant'
), (
    -1257440,
    -1257406,
    -1257422,
    'Applicant'
);

-- -----------------------------------------------------------------------------
-- Scenario: Mandatory Respondent data and stored status and arrears pass through.
-- Setup: The fixtures include Live and Completed cases and have no order terms.
-- Expected: The view preserves the stored values and omits the account without a Respondent link.
-- -----------------------------------------------------------------------------
SELECT results_eq(
    $$SELECT jsonb_build_array(respondent_account_id, respondent_account_number, business_unit_id,
                               account_status, total_arrears, respondent_forenames, respondent_surname,
                               respondent_birth_date, respondent_postcode)
        FROM public.v_search_respondent_accounts
       WHERE respondent_account_id BETWEEN -1257406 AND -1257401
       ORDER BY respondent_account_id DESC$$,
    $$VALUES ('[-1257401,"00057401",31274,"L",0,null,null,null,null]'::jsonb),
             ('[-1257402,"00057402",31274,"L",1.25,"Test R","Anchor","1980-01-02","ZZ1 1ZZ"]'::jsonb),
             ('[-1257403,"00057403",31274,"C",12.345,"Test R","Anchor","1980-01-02","ZZ1 1ZZ"]'::jsonb),
             ('[-1257404,"00057404",31274,"L",8.50,"Test R","Anchor","1980-01-02","ZZ1 1ZZ"]'::jsonb),
             ('[-1257405,"00057405",31274,"C",2,"Test R","Anchor","1980-01-02","ZZ1 1ZZ"]'::jsonb)$$,
    'returns the stored case identity, Respondent attributes, status and arrears');

-- -----------------------------------------------------------------------------
-- Scenario: Only Applicant associations populate the optional projection.
-- Setup: A Central Authority ID collides with a creditor ID, and one linked creditor has no party.
-- Expected: Both zero-Applicant cases survive, linked accounts follow their own party, and nulls persist.
-- -----------------------------------------------------------------------------
SELECT results_eq(
    $$SELECT jsonb_build_array(respondent_account_id, applicant_account_id, applicant_account_number,
                               applicant_party_id, applicant_organisation, applicant_organisation_name,
                               applicant_forenames, applicant_surname, applicant_birth_date, applicant_postcode)
        FROM public.v_search_respondent_accounts
       WHERE respondent_account_id BETWEEN -1257406 AND -1257401
       ORDER BY respondent_account_id DESC$$,
    $$VALUES ('[-1257401,null,null,null,null,null,null,null,null,null]'::jsonb),
             ('[-1257402,null,null,null,null,null,null,null,null,null]'::jsonb),
             ('[-1257403,-1257422,"00057422",-1257413,false,null,"Test A","Linked","1991-02-03","ZZ2 2ZZ"]'::jsonb),
             ('[-1257404,-1257423,"00057423",-1257414,true,"Synthetic Applicant Ltd",null,null,null,"ZZ3 3ZZ"]'::jsonb),
             ('[-1257405,-1257424,"00057424",null,null,null,null,null,null,null]'::jsonb)$$,
    'retains optional cases and resolves only the typed Applicant account and party');

-- -----------------------------------------------------------------------------
-- Scenario: The projection has one row for each expected published case.
-- Setup: Scope the checks to the synthetic case ID range only.
-- Expected: The complete expected identity set is present and there are no multiplied rows.
-- -----------------------------------------------------------------------------
SELECT set_eq(
    $$SELECT respondent_account_id FROM public.v_search_respondent_accounts
       WHERE respondent_account_id BETWEEN -1257406 AND -1257401$$,
    $$VALUES (-1257401::bigint), (-1257402::bigint), (-1257403::bigint), (-1257404::bigint),
             (-1257405::bigint)$$,
    'includes exactly the fixtures with a Respondent association');
SELECT ok(
    (SELECT count(*) = count(DISTINCT respondent_account_id)
       FROM public.v_search_respondent_accounts
      WHERE respondent_account_id BETWEEN -1257406 AND -1257401),
    'each expected Respondent case identity contributes one view row');

SELECT * FROM finish();
ROLLBACK;
