/**
 * OPAL Program
 *
 * MODULE      : v_search_minor_creditor_accounts_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the Minor Creditor search view projection and its creditor-to-case associations.
 *
 * CHANGE HISTORY:
 *
 * Date        Author           Ticket        Nature of Change
 * ----------  ---------------  ------------  ----------------------------------------
 * 10/12/2026  Kamil Abdulsalam PO-12575      Initial pgTAP test suite.
 */
-- OPAL-DB-UPGRADE {"id":"search_minor_creditor_accounts.create","candidate":"ddl/V1_70__create_v_search_minor_creditor_accounts.sql","scope":"both","data":"migration-created-only","inputs":["src/main/resources/db/migration/ddl/V1_20__create_parties_table.sql","src/main/resources/db/migration/ddl/V1_26__create_respondent_accounts_table.sql","src/main/resources/db/migration/ddl/V1_27__create_creditor_accounts_table.sql","src/main/resources/db/migration/ddl/V1_29__create_order_terms_table.sql","src/main/resources/db/migration/ddl/V1_62__add_order_terms_result_responses.sql"],"contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_search_minor_creditor_accounts"}],"replaced":[]},"preserve":{"rows":["public.parties","public.creditor_accounts","public.order_terms"],"tables":["public.parties","public.creditor_accounts","public.order_terms"],"routines":[],"enums":["public.t_creditor_account_type_enum"],"sequences":["public.party_id_seq","public.creditor_account_id_seq","public.order_terms_id_seq"]},"assertion":"search_minor_creditor_accounts.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;
SELECT plan(11);

-- ---------------------------------------------------------------------------
-- Scenario: Search Cases can read the agreed view and typed projection.
-- Setup:    Inspect the public view after Flyway migration.
-- Expected: Ten ordered, default-free columns and the documented row grain.
-- ---------------------------------------------------------------------------
SELECT has_view('public', 'v_search_minor_creditor_accounts', 'Minor Creditor case association view exists');

SELECT is((SELECT relkind::text FROM pg_class WHERE oid = 'public.v_search_minor_creditor_accounts'::regclass),
          'v', 'relation is an ordinary PostgreSQL view');

SELECT is(
    (SELECT array_agg(attname || ' ' || format_type(atttypid, atttypmod) ORDER BY attnum)
       FROM pg_attribute
      WHERE attrelid = 'public.v_search_minor_creditor_accounts'::regclass
        AND attnum > 0 AND NOT attisdropped),
    ARRAY['creditor_account_id bigint', 'account_number character varying(20)', 'business_unit_id smallint',
          'party_id bigint', 'organisation boolean', 'surname character varying(50)',
          'forenames character varying(50)', 'organisation_name character varying(80)',
          'postcode character varying(10)', 'respondent_account_id bigint'],
    'ordered projection retains the source types and widths'
);
SELECT is_empty(
    $$SELECT 1 FROM pg_attrdef WHERE adrelid = 'public.v_search_minor_creditor_accounts'::regclass$$,
    'view columns have no defaults'
);
SELECT is(
    obj_description('public.v_search_minor_creditor_accounts'::regclass, 'pg_class'),
    'One row per linked Minor Creditor account and Respondent case. The Business Unit belongs to the creditor account.',
    'view comment identifies the pair and unit owner'
);

-- ---------------------------------------------------------------------------
-- Scenario: Multiple terms link the same creditor to one case or to different cases.
-- Setup:    Two units, two cases, three eligible creditors and four exclusion controls.
-- Expected: Exactly four pairs, including both owners of the shared account number.
-- ---------------------------------------------------------------------------
CREATE TEMP TABLE fixture_refs AS
SELECT (SELECT min(country_id) FROM public.countries) AS country_id,
       (SELECT min(application_id) FROM public.maintenance_applications) AS application_id,
       (SELECT min(result_id) FROM public.results WHERE order_term AND active) AS result_id;

-- Fail setup on a missing reference or fixture key collision. Explicit keys avoid consuming sequences.
ALTER TABLE fixture_refs ALTER COLUMN country_id SET NOT NULL,
                         ALTER COLUMN application_id SET NOT NULL,
                         ALTER COLUMN result_id SET NOT NULL;

INSERT INTO public.business_units (business_unit_id, business_unit_code, business_unit_name,
                                   business_unit_type, welsh_language)
VALUES (32571, 'T75A', 'Synthetic unit A', 'Area', false),
       (32572, 'T75B', 'Synthetic unit B', 'Area', false);

INSERT INTO public.parties (party_id, organisation, surname, forenames, organisation_name, postcode,
                            address_line_1, restrict_personal_information, country_id)
SELECT p.party_id, p.organisation, p.surname, p.forenames, p.organisation_name, p.postcode,
       'Synthetic address', false, ref.country_id
FROM (VALUES (1257511, false, 'Individual A', 'Fixture A', NULL, 'TEST A'),
             (1257512, true,  NULL, NULL, 'Company B', 'TEST B'),
             (1257513, NULL,  'Individual C', NULL, NULL, NULL)
     ) AS p(party_id, organisation, surname, forenames, organisation_name, postcode)
CROSS JOIN fixture_refs AS ref;

INSERT INTO public.respondent_accounts (
    respondent_account_id, business_unit_id, account_number, application_id, account_balance, orders_balance,
    orders_amount, payment_period, total_arrears, account_status, last_movement_date, date_arrears_last_updated,
    allow_cheques, cheque_clearance_period, credit_trans_clearance_period, casefile_type, interest_flag,
    indexation, payment_arrangement, version_number
)
SELECT c.case_id, 32571, c.account_number, ref.application_id, 0, 0, 0, 'Weekly', 0, 'L',
       DATE '2026-01-01', DATE '2026-01-01', true, 10, 0, 'REMO In', false, 'None', 'Court', 1
FROM (VALUES (1257521, 'CASE-X'), (1257522, 'CASE-Y')) AS c(case_id, account_number)
CROSS JOIN fixture_refs AS ref;

INSERT INTO public.creditor_accounts (
    creditor_account_id, business_unit_id, account_number, creditor_account_type,
    minor_creditor_party_id, from_suspense, hold_payout, pay_by_bacs
)
VALUES (1257501, 32571, 'SHARED',   'MN', 1257511, false, false, false),
       (1257502, 32572, 'SHARED',   'MN', 1257512, false, false, false),
       (1257503, 32571, 'ACCT-C',   'MN', 1257513, false, false, false),
       (1257504, 32571, 'NO-TERM',  'MN', 1257511, true,  false, false),
       (1257505, 32571, 'NO-PARTY', 'MN', NULL,    false, false, false),
       (1257506, 32571, 'MAJOR',    'MJ', 1257511, false, false, false),
       (1257507, 32571, 'FUND',     'CF', 1257511, false, false, false);

INSERT INTO public.order_terms (order_terms_id, respondent_account_id, creditor_account_id, result_id,
                                posted_date, imposed_date, imposed_amount, completed)
SELECT t.term_id, t.case_id, t.creditor_id, ref.result_id, DATE '2026-01-01', DATE '2026-01-01', 10, t.completed
FROM (VALUES (1257531, 1257521, 1257501, false), (1257532, 1257521, 1257501, true),
             (1257533, 1257522, 1257501, true),  (1257534, 1257521, 1257502, false),
             (1257535, 1257522, 1257503, false), (1257536, 1257521, 1257505, false),
             (1257537, 1257521, 1257506, false), (1257538, 1257521, 1257507, false)
     ) AS t(term_id, case_id, creditor_id, completed)
CROSS JOIN fixture_refs AS ref;

-- Compare a sorted bag of all projected values. Duplicate rows remain visible.
SELECT is(
    (SELECT jsonb_agg(jsonb_build_array(creditor_account_id, account_number, business_unit_id, party_id,
                                       organisation, surname, forenames, organisation_name, postcode,
                                       respondent_account_id) ORDER BY creditor_account_id, respondent_account_id)
       FROM public.v_search_minor_creditor_accounts WHERE respondent_account_id IN (1257521, 1257522)),
    '[[1257501,"SHARED",32571,1257511,false,"Individual A","Fixture A",null,"TEST A",1257521],
      [1257501,"SHARED",32571,1257511,false,"Individual A","Fixture A",null,"TEST A",1257522],
      [1257502,"SHARED",32572,1257512,true,null,null,"Company B","TEST B",1257521],
      [1257503,"ACCT-C",32571,1257513,null,"Individual C",null,null,null,1257522]]'::jsonb,
    'the four distinct linked pairs retain the expected identities, unit and party attributes'
);
SELECT is_empty(
    $$SELECT 1 FROM public.v_search_minor_creditor_accounts WHERE creditor_account_id BETWEEN 1257504 AND 1257507$$,
    'unlinked, party-less, Major Creditor and Central Fund controls produce no rows'
);

-- ---------------------------------------------------------------------------
-- Scenario: Match by the stored classifier, then expand a case independently.
-- Setup:    Only B matches the company criterion; A shares case X with B.
-- Expected: False and null qualify as individuals, true qualifies as company, X returns both creditors.
-- ---------------------------------------------------------------------------
SELECT results_eq(
    $$SELECT DISTINCT creditor_account_id FROM public.v_search_minor_creditor_accounts
      WHERE creditor_account_id BETWEEN 1257501 AND 1257507 AND organisation IS NOT TRUE ORDER BY 1$$,
    ARRAY[1257501, 1257503]::bigint[], 'individual matching includes stored false and null'
);
SELECT results_eq(
    $$SELECT DISTINCT creditor_account_id FROM public.v_search_minor_creditor_accounts
      WHERE creditor_account_id BETWEEN 1257501 AND 1257507 AND organisation IS TRUE ORDER BY 1$$,
    ARRAY[1257502]::bigint[], 'company matching includes only stored true'
);
CREATE TEMP VIEW expanded_case AS
SELECT v.*
FROM public.v_search_minor_creditor_accounts AS v
WHERE v.respondent_account_id IN (
    SELECT respondent_account_id FROM public.v_search_minor_creditor_accounts
    WHERE business_unit_id = 32572 AND organisation IS TRUE AND organisation_name = 'Company B'
);
CREATE TEMP TABLE first_expansion AS SELECT * FROM expanded_case;

SELECT results_eq(
    $$SELECT creditor_account_id FROM first_expansion ORDER BY creditor_account_id$$,
    ARRAY[1257501, 1257502]::bigint[], 'expanding the matching case returns every eligible Minor Creditor once'
);
SELECT bag_eq(
    $$SELECT * FROM expanded_case$$, $$SELECT * FROM first_expansion$$,
    'a repeat read of the same case preserves every projected row and its multiplicity'
);

SELECT * FROM finish();
ROLLBACK;
