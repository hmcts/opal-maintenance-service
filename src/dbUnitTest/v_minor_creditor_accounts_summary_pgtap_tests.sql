/**
 * OPAL Program
 *
 * MODULE      : v_minor_creditor_accounts_summary_pgtap_tests.sql
 *
 * DESCRIPTION : Check the Minor Creditor summary on fresh and upgraded schemas.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                Ticket        Nature of Change
 * ----------  --------------------  ------------  ----------------------------------------
 * 22/12/2026  Senna Semakula-Buuza  PO-11816      Initial pgTAP test suite.
 */

-- OPAL-DB-UPGRADE {"id":"minor_creditor_accounts_summary.create","candidate":"ddl/V1_91__create_v_minor_creditor_accounts_summary.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_minor_creditor_accounts_summary"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"minor_creditor_accounts_summary.current"}}
\set ON_ERROR_STOP 1
\if :{?opal_assertion_group}
\else
    \set opal_assertion_group minor_creditor_accounts_summary.current
\endif
SELECT :'opal_assertion_group' = 'minor_creditor_accounts_summary.current' AS supported_group \gset
\if :supported_group
\else
    DO $group$ BEGIN RAISE EXCEPTION 'Unknown Minor Creditor summary assertion group'; END; $group$;
\endif

BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SELECT plan(9);

-- -----------------------------------------------------------------------------
-- Scenario: The service reads an ordinary view with a fixed public projection.
-- Setup: Use the schema installed by Flyway on either path.
-- Expected: Exactly 24 columns in order, with the agreed types and widths.
-- -----------------------------------------------------------------------------
SELECT is(
    (SELECT relkind::text FROM pg_catalog.pg_class
      WHERE oid = to_regclass('public.v_minor_creditor_accounts_summary')),
    'v'::text, 'summary is an ordinary view in public'
);

SELECT results_eq(
    $$SELECT a.attname::text COLLATE "default",
             format_type(a.atttypid, a.atttypmod) COLLATE "default"
        FROM pg_catalog.pg_attribute a
       WHERE a.attrelid = to_regclass('public.v_minor_creditor_accounts_summary')
         AND a.attnum > 0 AND NOT a.attisdropped
       ORDER BY a.attnum$$,
    $$VALUES ('creditor_account_id', 'bigint'),
             ('party_id', 'bigint'),
             ('account_number', 'character varying(20)'),
             ('version_number', 'bigint'),
             ('pay_by_bacs', 'boolean'),
             ('organisation', 'boolean'),
             ('organisation_name', 'character varying(80)'),
             ('title', 'character varying(20)'),
             ('forenames', 'character varying(50)'),
             ('surname', 'character varying(50)'),
             ('address_line_1', 'character varying(35)'),
             ('address_line_2', 'character varying(35)'),
             ('address_line_3', 'character varying(35)'),
             ('address_line_4', 'character varying(35)'),
             ('address_line_5', 'character varying(35)'),
             ('postcode', 'character varying(10)'),
             ('country_id', 'bigint'),
             ('respondent_account_id', 'bigint'),
             ('respondent_account_number', 'character varying(20)'),
             ('respondent_account_party_id', 'bigint'),
             ('respondent_party_id', 'bigint'),
             ('respondent_title', 'character varying(20)'),
             ('respondent_forenames', 'character varying(50)'),
             ('respondent_surname', 'character varying(50)')$$,
    'exact ordered column names and types exclude banking and restrictions'
);

-- -----------------------------------------------------------------------------
-- Scenario: An individual has a complete international address and no order terms.
-- Setup: Create isolated references and MN accounts before introducing any terms.
-- Expected: One summary for A with no linked Respondent and no defaults for stored nulls.
-- -----------------------------------------------------------------------------
INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    welsh_language
) VALUES (
    31816,
    'SM16',
    'Synthetic unit 11816',
    'Area',
    FALSE
);

INSERT INTO public.countries (
    country_id,
    cjs_code,
    country_name,
    date_used_from,
    active
) VALUES (
    -11816001,
    31816,
    'Synthetic overseas country',
    DATE '2000-01-01',
    TRUE
);

INSERT INTO public.maintenance_applications (
    application_id,
    application_code,
    application_title,
    application_group,
    active,
    date_used_from
) VALUES (
    -31816,
    'S11816',
    'Synthetic application 11816',
    'Synthetic',
    TRUE,
    DATE '2000-01-01'
);

INSERT INTO public.results (
    result_id,
    result_title,
    order_term,
    enforcement_result,
    case_result,
    active,
    order_accruing,
    requires_creditor,
    enforcement_hold,
    requires_enforcer,
    generates_hearing,
    generates_warrant,
    lists_monies,
    requires_employment_data,
    allow_additional_action,
    manual_enforcement,
    auto_enforcement
) VALUES (
    'S11816',
    'Synthetic order term 11816',
    TRUE,
    FALSE,
    FALSE,
    TRUE,
    FALSE,
    TRUE,
    FALSE,
    FALSE,
    FALSE,
    FALSE,
    FALSE,
    FALSE,
    FALSE,
    FALSE,
    FALSE
);

INSERT INTO public.parties (
    party_id,
    organisation,
    title,
    forenames,
    surname,
    address_line_1,
    address_line_2,
    address_line_3,
    address_line_4,
    address_line_5,
    postcode,
    country_id,
    restrict_personal_information,
    account_type
) VALUES (
    -11816401,
    NULL,
    'Dr',
    'Synthetic A',
    'Creditor A',
    'Unit A',
    'Line B',
    'District C',
    'Region D',
    'Province E',
    'AB-123',
    -11816001,
    TRUE,
    'Minor Creditor'
);

INSERT INTO public.parties (
    party_id,
    organisation,
    organisation_name,
    address_line_1,
    country_id,
    restrict_personal_information,
    account_type
) VALUES (
    -11816402,
    TRUE,
    'Synthetic Organisation B',
    'Building B',
    -11816001,
    FALSE,
    'Minor Creditor'
);

INSERT INTO public.creditor_accounts (
    creditor_account_id,
    business_unit_id,
    account_number,
    creditor_account_type,
    minor_creditor_party_id,
    from_suspense,
    hold_payout,
    pay_by_bacs,
    version_number
)
SELECT f.id,
       31816,
       f.num,
       f.kind::public.t_creditor_account_type_enum,
       f.party,
       FALSE,
       TRUE,
       f.bacs,
       f.ver
  FROM (VALUES
       (-11816301, 'MC-A', 'MN', -11816401, TRUE,  NULL),
       (-11816302, 'MC-B', 'MN', -11816402, FALSE, 42),
       (-11816303, 'MC-C', 'MN', NULL,      FALSE, 3),
       (-11816304, 'MJ-D', 'MJ', NULL,      FALSE, 4),
       (-11816305, 'CF-E', 'CF', NULL,      FALSE, 5)
  ) AS f(id, num, kind, party, bacs, ver);

SELECT results_eq(
    $$SELECT jsonb_build_array(
                 creditor_account_id, party_id, account_number, version_number, pay_by_bacs,
                 organisation, organisation_name, title, forenames, surname,
                 address_line_1, address_line_2, address_line_3, address_line_4, address_line_5,
                 postcode, country_id, respondent_account_id, respondent_account_number,
                 respondent_account_party_id, respondent_party_id, respondent_title,
                 respondent_forenames, respondent_surname)
        FROM public.v_minor_creditor_accounts_summary
       WHERE creditor_account_id = -11816301$$,
    $$VALUES ('[-11816301,-11816401,"MC-A",null,true,null,null,"Dr","Synthetic A","Creditor A",
                "Unit A","Line B","District C","Region D","Province E","AB-123",-11816001,
                null,null,null,null,null,null,null]'::jsonb)$$,
    'individual with five address lines, nullable organisation and version, no terms'
);

-- -----------------------------------------------------------------------------
-- Scenario: Organisation, missing creditor party and excluded account types.
-- Setup: B has only its mandatory address fields. C has no party. D and E are MJ and CF.
-- Expected: Keep B and C, exclude D, E and an unknown account.
-- -----------------------------------------------------------------------------
SELECT results_eq(
    $$SELECT jsonb_build_array(
                 creditor_account_id, party_id, account_number, version_number, pay_by_bacs,
                 organisation, organisation_name, title, forenames, surname,
                 address_line_1, address_line_2, address_line_3, address_line_4, address_line_5,
                 postcode, country_id, respondent_account_id)
        FROM public.v_minor_creditor_accounts_summary
       WHERE creditor_account_id IN (-11816302, -11816303)
       ORDER BY creditor_account_id DESC$$,
    $$VALUES ('[-11816302,-11816402,"MC-B",42,false,true,"Synthetic Organisation B",null,null,null,
                "Building B",null,null,null,null,null,-11816001,null]'::jsonb),
             ('[-11816303,null,"MC-C",3,false,null,null,null,null,null,
                null,null,null,null,null,null,null,null]'::jsonb)$$,
    'organisation with optional fields absent and MN account without a party both survive'
);

SELECT is_empty(
    $$SELECT creditor_account_id FROM public.v_minor_creditor_accounts_summary
       WHERE creditor_account_id IN (-11816304, -11816305, -11816999)$$,
    'MJ, CF and unknown account selections produce no rows'
);

-- -----------------------------------------------------------------------------
-- Scenario: Repeated terms, completed and expired links, role collisions and another creditor.
-- Setup: A has two terms on R1 and a completed expired term on R2. B alone has a term on R3.
-- Expected: A returns exactly R1 and R2. Applicant and Central Authority IDs cannot supply parties.
-- -----------------------------------------------------------------------------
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
SELECT f.id,
       31816,
       f.num,
       -31816,
       0,
       0,
       0,
       'Monthly',
       0,
       'L',
       TIMESTAMP '2025-01-01',
       TIMESTAMP '2025-01-01',
       FALSE,
       0,
       0,
       'REMO In',
       FALSE,
       'None',
       'Court',
       1
  FROM (VALUES
       (-11816101, 'R1'),
       (-11816102, 'R2'),
       (-11816103, 'R3')
  ) AS f(id, num);

INSERT INTO public.parties (
    party_id,
    organisation,
    title,
    forenames,
    surname,
    address_line_1,
    country_id,
    restrict_personal_information,
    account_type
)
SELECT f.id,
       FALSE,
       f.title,
       f.given_name,
       f.family_name,
       'Synthetic address',
       -11816001,
       TRUE,
       'Respondent'
  FROM (VALUES
       (-11816301, 'Dr', 'Synthetic R1', 'Party One'),
       (-11816412, 'Ms', 'Synthetic R2', 'Party Two')
  ) AS f(id, title, given_name, family_name);

-- R1 party ID equals A creditor ID. R3 has only an Applicant link to A.
-- The synthetic authority target deliberately collides with the R2 party ID.
INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    associated_account_id,
    association_type
)
SELECT f.id,
       f.respondent,
       f.target_id,
       f.role_name::public.t_association_type_enum
  FROM (VALUES
       (-11816201, -11816101, -11816301, 'Respondent'),
       (-11816202, -11816102, -11816412, 'Respondent'),
       (-11816203, -11816103, -11816301, 'Applicant'),
       (-11816204, -11816101, -11816412, 'Central Authority')
  ) AS f(id, respondent, target_id, role_name);

INSERT INTO public.order_terms (
    order_terms_id,
    respondent_account_id,
    creditor_account_id,
    result_id,
    posted_date,
    imposed_date,
    imposed_amount,
    completed,
    expiry_date,
    expiry_terms
)
SELECT f.id,
       f.respondent,
       f.creditor,
       'S11816',
       TIMESTAMP '2025-01-02',
       TIMESTAMP '2025-01-01',
       10,
       f.done,
       f.expires,
       f.expires IS NOT NULL
  FROM (VALUES
       (-11816501, -11816101, -11816301, FALSE, NULL),
       (-11816502, -11816101, -11816301, FALSE, NULL),
       (-11816503, -11816102, -11816301, TRUE,  TIMESTAMP '2025-02-01'),
       (-11816504, -11816103, -11816302, FALSE, NULL)
  ) AS f(id, respondent, creditor, done, expires);

SELECT results_eq(
    $$SELECT jsonb_build_array(
                 creditor_account_id, party_id, respondent_account_id, respondent_account_number,
                 respondent_account_party_id, respondent_party_id, respondent_title,
                 respondent_forenames, respondent_surname)
        FROM public.v_minor_creditor_accounts_summary
       WHERE creditor_account_id = -11816301
       ORDER BY respondent_account_id DESC$$,
    $$VALUES ('[-11816301,-11816401,-11816101,"R1",-11816201,-11816301,"Dr","Synthetic R1","Party One"]'::jsonb),
             ('[-11816301,-11816401,-11816102,"R2",-11816202,-11816412,"Ms","Synthetic R2","Party Two"]'::jsonb)$$,
    'repeated terms collapse, expired completed link survives, only typed parties appear'
);

-- -----------------------------------------------------------------------------
-- Scenario: A linked account has no Respondent association.
-- Setup: B links to R3, whose only relationship is Applicant with a colliding target ID.
-- Expected: Keep R3 identity with null association and party fields.
-- -----------------------------------------------------------------------------
SELECT results_eq(
    $$SELECT jsonb_build_array(
                 creditor_account_id, respondent_account_id, respondent_account_number,
                 respondent_account_party_id, respondent_party_id, respondent_title,
                 respondent_forenames, respondent_surname)
        FROM public.v_minor_creditor_accounts_summary
       WHERE creditor_account_id = -11816302$$,
    $$VALUES ('[-11816302,-11816103,"R3",null,null,null,null,null]'::jsonb)$$,
    'B retains R3 without borrowing an Applicant or another creditor linked account'
);

-- -----------------------------------------------------------------------------
-- Scenario: An association exists but its polymorphic party target is absent.
-- Setup: Add an R3 Respondent association with an unused party ID.
-- Expected: Retain the account and association IDs with null party values.
-- -----------------------------------------------------------------------------
INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    associated_account_id,
    association_type
) VALUES (
    -11816205,
    -11816103,
    -11816499,
    'Respondent'
);

SELECT results_eq(
    $$SELECT jsonb_build_array(
                 respondent_account_id, respondent_account_party_id, respondent_party_id,
                 respondent_title, respondent_forenames, respondent_surname)
        FROM public.v_minor_creditor_accounts_summary
       WHERE creditor_account_id = -11816302$$,
    $$VALUES ('[-11816103,-11816205,null,null,null,null]'::jsonb)$$,
    'missing party leaves a distinct association with no invented party identity'
);

-- -----------------------------------------------------------------------------
-- Scenario: Two association records identify the same Respondent party.
-- Setup: Add a second Respondent association on R1, which already has two terms.
-- Expected: Both association IDs survive once each and R2 still appears once.
-- -----------------------------------------------------------------------------
INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    associated_account_id,
    association_type
) VALUES (
    -11816206,
    -11816101,
    -11816301,
    'Respondent'
);

SELECT results_eq(
    $$SELECT respondent_account_id, respondent_account_party_id, respondent_party_id
        FROM public.v_minor_creditor_accounts_summary
       WHERE creditor_account_id = -11816301
       ORDER BY respondent_account_id DESC, respondent_account_party_id DESC$$,
    $$VALUES (-11816101::bigint, -11816201::bigint, -11816301::bigint),
             (-11816101::bigint, -11816206::bigint, -11816301::bigint),
             (-11816102::bigint, -11816202::bigint, -11816412::bigint)$$,
    'two distinct associations survive without multiplication by term count'
);

SELECT * FROM finish();
ROLLBACK;
