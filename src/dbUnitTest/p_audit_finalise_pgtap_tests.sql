/**
 * OPAL Program
 *
 * MODULE      : p_audit_finalise_pgtap_tests.sql
 *
 * DESCRIPTION : Check amendment values, account IDs, rollback and snapshot removal.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 23/12/2026  Chris Larkin  PO-11798      Verify audit finalisation.
 */

-- OPAL-DB-UPGRADE {"id":"p_audit_finalise.create","candidate":"ddl/V1_96__create_p_audit_finalise.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"routine","identity":"public.p_audit_finalise(bigint,public.t_associated_record_type_enum,smallint,character varying,character varying)"}],"replaced":[]},"preserve":{"rows":["public.amendments","public.amendment_fields"],"tables":[],"routines":[],"enums":[],"sequences":["public.amendment_id_seq"]},"assertion":"audit_finalise.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'Pacific/Auckland';
SET LOCAL DateStyle = 'SQL, DMY';
SET LOCAL client_min_messages = NOTICE;
SET LOCAL lock_timeout = '5s';
SET LOCAL statement_timeout = '90s';
SELECT plan(37);

-- -----------------------------------------------------------------------------
-- Scenario: Check the Finalise signature.
-- Setup: Read the procedure and parameter definitions from PostgreSQL.
-- Expected: Five required inputs, caller permissions and no return value.
-- -----------------------------------------------------------------------------

SELECT ok(EXISTS (
    SELECT 1 FROM pg_proc
     WHERE oid = TO_REGPROCEDURE('public.p_audit_finalise(bigint,public.t_associated_record_type_enum,smallint,character varying,character varying)')
       AND prokind = 'p' AND proargmodes IS NULL AND pronargdefaults = 0
       AND proargnames = ARRAY['pi_associated_account_id','pi_record_type',
                               'pi_business_unit_id','pi_amended_by','pi_function_code']
       AND prorettype = 'void'::REGTYPE AND NOT proretset AND NOT prosecdef
), 'Finalise exposes the five required IN parameters');

-- -----------------------------------------------------------------------------
-- Scenario: Check that each amendment belongs to the right account.
-- Setup: Create two Respondents and two Creditors. Link one Creditor to an Applicant.
-- Expected: Each account has only the expected amendments, with the correct author and time.
-- -----------------------------------------------------------------------------

INSERT INTO public.countries (
    country_id, cjs_code, country_name, date_used_from, active
) VALUES
    (-31699, 31699, 'Fixture country 31699', DATE '2026-01-01', TRUE),
    (-31698, 31698, 'Fixture country 31698', DATE '2026-01-01', TRUE);

INSERT INTO public.business_units (
    business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language
) VALUES
    (31699, 'F699', 'Fixture BU 31699', 'Area', FALSE),
    (31698, 'F698', 'Fixture BU 31698', 'Area', FALSE);

-- Use different party and account IDs to catch amendments recorded against the wrong ID.
INSERT INTO public.parties (
    party_id, organisation, surname, address_line_1, country_id, restrict_personal_information, account_type
) VALUES
    (-1179833, FALSE, 'Fixture 31699', 'Synthetic', -31699, FALSE, 'Minor Creditor'),
    (-1179834, FALSE, 'Fixture 31698', 'Synthetic', -31698, FALSE, 'Minor Creditor');

INSERT INTO public.creditor_accounts (
    creditor_account_id, business_unit_id, account_number, creditor_account_type,
    minor_creditor_party_id, from_suspense, hold_payout, pay_by_bacs, non_uk_bank_detail
) VALUES
    (-31699, 31699, 'C31699', 'MN', -1179833, FALSE, FALSE, FALSE, '{"iban":""}'::JSON),
    (-31698, 31698, 'C31698', 'MN', -1179834, FALSE, FALSE, FALSE, '{"iban":""}'::JSON);

INSERT INTO public.maintenance_applications (
    application_id,
    application_code,
    application_title,
    application_group,
    active,
    date_used_from
) VALUES (
    31699,
    'FA698',
    'Audit fixture',
    'Synthetic',
    TRUE,
    DATE '2026-01-01'
);

INSERT INTO public.parties (
    party_id,
    organisation,
    surname,
    address_line_1,
    country_id,
    restrict_personal_information,
    account_type
) VALUES (
    -1179831,
    FALSE,
    'Respondent A',
    'Synthetic',
    -31699,
    FALSE,
    'Respondent'
), (
    -1179832,
    FALSE,
    'Respondent B',
    'Synthetic',
    -31699,
    FALSE,
    'Respondent'
);

INSERT INTO public.aliases (
    alias_id,
    party_id,
    sequence_number,
    forenames,
    surname
) VALUES (
    -1179801,
    -1179831,
    2,
    'Alias two',
    'Fixture'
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
    version_number,
    account_comment
) VALUES (
    -1179801,
    31699,
    'R698A',
    31699,
    0,
    0,
    0,
    'Weekly',
    0,
    'L',
    DATE '2026-01-01',
    DATE '2026-01-01',
    FALSE,
    0,
    0,
    'REMO In',
    FALSE,
    'None',
    'Court',
    1,
    'Before A'
), (
    -1179802,
    31699,
    'R698B',
    31699,
    0,
    0,
    0,
    'Weekly',
    0,
    'L',
    DATE '2026-01-01',
    DATE '2026-01-01',
    FALSE,
    0,
    0,
    NULL,
    FALSE,
    'None',
    'Court',
    1,
    'Before B'
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    associated_account_id,
    association_type
) VALUES (
    -1179801,
    -1179801,
    -1179831,
    'Respondent'
), (
    -1179802,
    -1179802,
    -1179832,
    'Respondent'
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id, respondent_account_id, associated_account_id, association_type
) VALUES (-1179803, -1179801, -31699, 'Applicant');

INSERT INTO public.major_creditors (
    major_creditor_id, business_unit_id, major_creditor_code, name, address_line_1, active, central_authority
) VALUES (-1179801, 31699, 'FA01', 'Authority A', 'Synthetic', FALSE, TRUE),
         (-1179802, 31699, 'FA02', 'Authority B', 'Synthetic', TRUE, TRUE);
INSERT INTO public.respondent_account_parties (
    respondent_account_party_id, respondent_account_id, associated_account_id, association_type
) VALUES (-1179804, -1179801, -1179801, 'Central Authority');

INSERT INTO public.debtor_detail (debtor_detail_id) VALUES (-1179801);
UPDATE public.respondent_accounts SET debtor_detail_id = -1179801 WHERE respondent_account_id = -1179801;
UPDATE public.parties SET birth_date = DATE '2000-02-29' WHERE party_id = -1179831;
CREATE TEMP TABLE original_audit ON COMMIT DROP AS SELECT * FROM public.amendments;

-- Use a different author for each test to catch extra amendments on any account.
CREATE FUNCTION pg_temp.matches_audit(
    actor TEXT, kind TEXT, account_id BIGINT, unit_id INTEGER, expected JSONB
) RETURNS BOOLEAN LANGUAGE sql AS $fn$
    SELECT COALESCE(JSONB_AGG(JSONB_BUILD_ARRAY(a.field_code, a.old_value, a.new_value)
                             ORDER BY a.field_code), '[]'::JSONB) = expected
       AND COALESCE(BOOL_AND(
               a.associated_record_type::TEXT = kind AND a.associated_record_id = account_id::TEXT
               AND a.business_unit_id = unit_id AND a.amended_by_name IS NULL
               AND a.function_code IS NOT DISTINCT FROM 'ACCOUNT_DETAILS'
               AND a.amended_date = (CURRENT_TIMESTAMP AT TIME ZONE 'UTC')
           ), TRUE)
      FROM public.amendments a WHERE a.amended_by = actor;
$fn$;

-- Return the original error code, message and detail for comparison.
CREATE FUNCTION pg_temp.failure(
    account_id BIGINT,
    kind public.t_associated_record_type_enum,
    unit_id SMALLINT DEFAULT 31699::SMALLINT,
    user_id VARCHAR DEFAULT 'F98-fail'
)
RETURNS TEXT[] LANGUAGE plpgsql AS $fn$
DECLARE
    v_detail TEXT;
BEGIN
    CALL public.p_audit_finalise(account_id, kind, unit_id, user_id, 'ACCOUNT_DETAILS');
    RETURN ARRAY['unexpected success'];
EXCEPTION WHEN OTHERS THEN
    GET STACKED DIAGNOSTICS v_detail = PG_EXCEPTION_DETAIL;
    RETURN ARRAY[SQLSTATE, SQLERRM, NULLIF(v_detail, '')];
END;
$fn$;

-- -----------------------------------------------------------------------------
-- Scenario: No audited value changes.
-- Setup: Set a null email to an empty string, remove a blank IBAN and edit excluded fields.
-- Expected: Each call removes only its own snapshot and writes no amendments.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-1179801, 'respondent_accounts');
CALL public.p_audit_initialise(-31699, 'creditor_accounts');
UPDATE public.parties SET email_1 = '', restriction_reason = 'Excluded' WHERE party_id = -1179831;
UPDATE public.debtor_detail SET other_personal_information = 'Excluded' WHERE debtor_detail_id = -1179801;
UPDATE public.creditor_accounts SET non_uk_bank_detail = NULL, pay_by_bacs = TRUE
 WHERE creditor_account_id = -31699;
CALL public.p_audit_finalise(-1179801, 'respondent_accounts', 31699::SMALLINT, 'F98-none-r', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-none-r', 'respondent_accounts', -1179801, 31699,
    '[]'::JSONB), 'Null to empty and excluded fields are silent');
SELECT ok(TO_REGCLASS('pg_temp.temp_respondent_account_amendment_list') IS NULL
      AND TO_REGCLASS('pg_temp.temp_creditor_account_amendment_list') IS NOT NULL,
      'Respondent cleanup preserves the Creditor snapshot');
CALL public.p_audit_finalise(-31699, 'creditor_accounts', 31699::SMALLINT, 'F98-none-c', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-none-c', 'creditor_accounts', -31699, 31699,
    '[]'::JSONB), 'Removing an empty IBAN and changing Pay by BACS are silent');
SELECT ok(TO_REGCLASS('pg_temp.temp_creditor_account_amendment_list') IS NULL,
          'No-change Creditor finalisation consumes the snapshot');

-- -----------------------------------------------------------------------------
-- Scenario: All 46 Respondent items change.
-- Setup: Change all items, remove alias 2 and edit another account's postcode.
-- Expected: The selected account gets 46 amendments with the correct values and UTC timestamp.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-1179801, 'respondent_accounts');
UPDATE public.parties
   SET title = ' Dr ', forenames = ' Example ', surname = 'Alpha', birth_date = DATE '2001-03-04',
       national_insurance_number = 'N3', restrict_personal_information = TRUE,
       address_line_1 = 'A1', address_line_2 = 'A2', address_line_3 = 'A3',
       address_line_4 = 'A4', address_line_5 = 'A5', postcode = 'Z10', country_id = -31698,
       email_1 = 'E1', email_2 = 'E2', main_telephone_number = 'T1', other_telephone_number = 'T2'
 WHERE party_id = -1179831;
UPDATE public.parties SET postcode = 'Other' WHERE party_id = -1179832;
DELETE FROM public.aliases WHERE alias_id = -1179801;
INSERT INTO public.aliases (alias_id, party_id, sequence_number, forenames, surname)
SELECT -1179810 - i, -1179831, i, 'Slot', i::TEXT FROM UNNEST(ARRAY[1,3,4,5]) AS positions(i);
UPDATE public.debtor_detail
   SET employer_name = 'Employer', employee_reference = 'Ref', employer_email = 'E3',
       employer_telephone = 'T3', employer_address_line_1 = 'B1', employer_address_line_2 = 'B2',
       employer_address_line_3 = 'B3', employer_address_line_4 = 'B4', employer_address_line_5 = 'B5',
       employer_postcode = 'Z30', employer_country_id = -31698
 WHERE debtor_detail_id = -1179801;
INSERT INTO public.third_party_contact (
    third_party_contact_id, name_organisation, relationship, reference,
    address_line_1, address_line_2, address_line_3, address_line_4, address_line_5, postcode, country
) VALUES (-1179801, 'Third', 'Role', 'R3', 'C1', 'C2', 'C3', 'C4', 'C5', 'Z40', -31698);
UPDATE public.respondent_accounts
   SET third_party_contact_id = -1179801, casefile_type = 'REMO Out', account_comment = 'After A',
       remo_reference = 'R56', ca_reference = 'R57'
 WHERE respondent_account_id = -1179801;
UPDATE public.respondent_account_parties SET associated_account_id = -1179802
 WHERE respondent_account_party_id = -1179804;
CALL public.p_audit_finalise(-1179801, 'respondent_accounts', 31699::SMALLINT, 'F98-all-r', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-all-r', 'respondent_accounts', -1179801, 31699,
    '[[1,"Respondent A","Dr Example Alpha"],
     [2,"2000-02-29","2001-03-04"],
     [3,null,"N3"],
     [4,"No","Yes"],
     [5,"Synthetic","A1"],
     [6,null,"A2"],
     [7,null,"A3"],
     [8,null,"A4"],
     [9,null,"A5"],
     [10,null,"Z10"],
     [11,"Fixture country 31699","Fixture country 31698"],
     [12,null,"E1"],
     [13,null,"E2"],
     [14,null,"T1"],
     [15,null,"T2"],
     [16,null,"Slot 1"],
     [17,"Alias two Fixture",null],
     [18,null,"Slot 3"],
     [19,null,"Slot 4"],
     [20,null,"Slot 5"],
     [21,null,"Employer"],
     [22,null,"Ref"],
     [23,null,"E3"],
     [24,null,"T3"],
     [25,null,"B1"],
     [26,null,"B2"],
     [27,null,"B3"],
     [28,null,"B4"],
     [29,null,"B5"],
     [30,null,"Z30"],
     [31,null,"Fixture country 31698"],
     [32,null,"Third"],
     [33,null,"Role"],
     [34,null,"R3"],
     [35,null,"C1"],
     [36,null,"C2"],
     [37,null,"C3"],
     [38,null,"C4"],
     [39,null,"C5"],
     [40,null,"Z40"],
     [41,null,"Fixture country 31698"],
     [54,"REMO In","REMO Out"],
     [55,"Before A","After A"],
     [56,null,"R56"],
     [57,null,"R57"],
     [58,"Authority A","Authority B"]]'::JSONB), 'Every Respondent item has its own code, values, owner, actor, function and UTC date');
SELECT ok(TO_REGCLASS('pg_temp.temp_respondent_account_amendment_list') IS NULL,
          'Changed Respondent snapshot is gone');

-- Keep these 46 amendments to check that later saves leave them unchanged.
CREATE TEMP TABLE first_batch ON COMMIT DROP AS
SELECT * FROM public.amendments WHERE amended_by = 'F98-all-r';

-- -----------------------------------------------------------------------------
-- Scenario: An alias ID changes and two countries share a name.
-- Setup: Keep the alias text unchanged and switch to the other country.
-- Expected: Only the country change is recorded. Both values show the same country name.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-1179801, 'respondent_accounts');
UPDATE public.aliases SET alias_id = -1179899 WHERE alias_id = -1179811;
UPDATE public.countries SET country_name = 'Fixture country 31698' WHERE country_id = -31699;
UPDATE public.parties SET country_id = -31699 WHERE party_id = -1179831;
CALL public.p_audit_finalise(-1179801, 'respondent_accounts', 31699::SMALLINT, 'F98-ref', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-ref', 'respondent_accounts', -1179801, 31699,
    '[[11,"Fixture country 31698","Fixture country 31698"]]'::JSONB), 'Reference IDs determine changes, alias row IDs do not');
UPDATE public.countries SET country_name = 'Fixture country 31699' WHERE country_id = -31699;

-- -----------------------------------------------------------------------------
-- Scenario: An individual Applicant updates personal and bank details.
-- Setup: Change the Applicant's details and add UK bank details with a blank IBAN.
-- Expected: The linked Creditor account gets one amendment for each applicable change.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-31699, 'creditor_accounts');
UPDATE public.parties
   SET title = 'Ms', forenames = 'Example', surname = 'Applicant', birth_date = DATE '2002-01-03',
       national_insurance_number = 'Excluded', foreign_authority_reference = 'Excluded',
       restrict_personal_information = TRUE, address_line_1 = 'A1', address_line_2 = 'A2',
       address_line_3 = 'A3', address_line_4 = 'A4', address_line_5 = 'A5',
       postcode = 'Z10', country_id = -31698, email_1 = 'E1', email_2 = 'E2',
       main_telephone_number = 'T1', other_telephone_number = 'T2'
 WHERE party_id = -1179833;
INSERT INTO public.aliases (alias_id, party_id, sequence_number, forenames, surname)
SELECT -1179820 - i, -1179833, i, 'Slot', i::TEXT FROM GENERATE_SERIES(1,5) AS positions(i);
UPDATE public.creditor_accounts SET third_party_contact_id = -1179801,
       bank_account_name = 'UK A', bank_sort_code = '111111', bank_account_number = '00000001',
       bank_account_reference = 'Pay A', non_uk_bank_detail = '{"iban":""}'
 WHERE creditor_account_id = -31699;
CALL public.p_audit_finalise(-31699, 'creditor_accounts', 31699::SMALLINT, 'F98-app', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-app', 'creditor_accounts', -31699, 31699,
    '[[1,"Fixture 31699","Ms Example Applicant"],
     [2,null,"2002-01-03"],
     [4,"No","Yes"],
     [5,"Synthetic","A1"],
     [6,null,"A2"],
     [7,null,"A3"],
     [8,null,"A4"],
     [9,null,"A5"],
     [10,null,"Z10"],
     [11,"Fixture country 31699","Fixture country 31698"],
     [12,null,"E1"],
     [13,null,"E2"],
     [14,null,"T1"],
     [15,null,"T2"],
     [16,null,"Slot 1"],
     [17,null,"Slot 2"],
     [18,null,"Slot 3"],
     [19,null,"Slot 4"],
     [20,null,"Slot 5"],
     [32,null,"Third"],
     [33,null,"Role"],
     [34,null,"R3"],
     [35,null,"C1"],
     [36,null,"C2"],
     [37,null,"C3"],
     [38,null,"C4"],
     [39,null,"C5"],
     [40,null,"Z40"],
     [41,null,"Fixture country 31698"],
     [42,"None or not applicable","UK Bank"],
     [43,null,"UK A"],
     [44,null,"111111"],
     [45,null,"00000001"],
     [46,null,"Pay A"]]'::JSONB), 'Linked individual owns the personal items and four UK items plus bank type');
SELECT ok(TO_REGCLASS('pg_temp.temp_creditor_account_amendment_list') IS NULL,
          'Changed Creditor snapshot is gone');

-- -----------------------------------------------------------------------------
-- Scenario: A UK account changes to a non-UK account.
-- Setup: Replace the UK details with all seven non-UK fields, then change only the IBAN.
-- Expected: Record each removal and addition separately. The second save records only the IBAN.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-31699, 'creditor_accounts');
UPDATE public.creditor_accounts
   SET bank_account_name = NULL, bank_sort_code = NULL, bank_account_number = NULL,
       bank_account_reference = NULL,
       non_uk_bank_detail = '{"account_name":"Outside","bic_or_swift_code":"TESTTEST","iban":"IBAN-A",
         "payment_reference":"Pay B","bank_name":"Bank B","branch_code_or_sort_code":"Branch","account_number":"Account"}'
 WHERE creditor_account_id = -31699;
CALL public.p_audit_finalise(-31699, 'creditor_accounts', 31699::SMALLINT, 'F98-switch', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-switch', 'creditor_accounts', -31699, 31699,
    '[[42,"UK Bank","Non-UK Bank"],
     [43,"UK A",null],
     [44,"111111",null],
     [45,"00000001",null],
     [46,"Pay A",null],
     [47,null,"Outside"],
     [48,null,"TESTTEST"],
     [49,null,"IBAN-A"],
     [50,null,"Pay B"],
     [51,null,"Bank B"],
     [52,null,"Branch"],
     [53,null,"Account"]]'::JSONB), 'UK values are removed and named non-UK values added separately');
CALL public.p_audit_initialise(-31699, 'creditor_accounts');
UPDATE public.creditor_accounts SET non_uk_bank_detail =
       JSONB_SET(non_uk_bank_detail::JSONB, '{iban}', '"IBAN-B"')::JSON
 WHERE creditor_account_id = -31699;
CALL public.p_audit_finalise(-31699, 'creditor_accounts', 31699::SMALLINT, 'F98-iban', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-iban', 'creditor_accounts', -31699, 31699,
    '[[49,"IBAN-A","IBAN-B"]]'::JSONB), 'Only the changed non-UK key is audited');

-- -----------------------------------------------------------------------------
-- Scenario: An organisation Applicant updates its details.
-- Setup: Change the organisation name, contact details, foreign reference and individual-only fields.
-- Expected: Only the organisation name, contact details and foreign reference are recorded.
-- -----------------------------------------------------------------------------

UPDATE public.parties SET organisation = TRUE, organisation_name = 'Org A', surname = NULL,
       forenames = NULL, title = NULL, foreign_authority_reference = NULL WHERE party_id = -1179833;
CALL public.p_audit_initialise(-31699, 'creditor_accounts');
UPDATE public.parties SET organisation_name = 'Org B', foreign_authority_reference = 'FA',
       email_1 = NULL, email_2 = 'Other', main_telephone_number = NULL, other_telephone_number = 'New',
       birth_date = NULL, restrict_personal_information = FALSE WHERE party_id = -1179833;
UPDATE public.creditor_accounts SET third_party_contact_id = NULL WHERE creditor_account_id = -31699;
DELETE FROM public.aliases WHERE party_id = -1179833;
CALL public.p_audit_finalise(-31699, 'creditor_accounts', 31699::SMALLINT, 'F98-org', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-org', 'creditor_accounts', -31699, 31699,
    '[[1,"Org A","Org B"],
     [12,"E1",null],
     [13,"E2","Other"],
     [14,"T1",null],
     [15,"T2","New"],
     [59,null,"FA"]]'::JSONB), 'Organisation Applicant excludes individual-only items');

-- -----------------------------------------------------------------------------
-- Scenario: A Minor Creditor can be an individual or an organisation.
-- Setup: Add non-UK bank details for an individual, then test removal for an organisation.
-- Expected: Only name, address and bank changes appear on the Minor Creditor account.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-31698, 'creditor_accounts');
UPDATE public.parties SET surname = 'Minor', email_1 = 'Excluded', main_telephone_number = 'Excluded',
       foreign_authority_reference = 'Excluded', birth_date = DATE '2000-01-01',
       restrict_personal_information = TRUE, postcode = 'M1' WHERE party_id = -1179834;
UPDATE public.creditor_accounts SET third_party_contact_id = -1179801,
       non_uk_bank_detail = '{"account_name":"Outside","payment_reference":"Pay"}'
 WHERE creditor_account_id = -31698;
CALL public.p_audit_finalise(-31698, 'creditor_accounts', 31698::SMALLINT, 'F98-minor', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-minor', 'creditor_accounts', -31698, 31698,
    '[[1,"Fixture 31698","Minor"],
     [10,null,"M1"],
     [42,"None or not applicable","Non-UK Bank"],
     [47,null,"Outside"],
     [50,null,"Pay"]]'::JSONB), 'Minor Creditor excludes Applicant-only changes');
UPDATE public.parties SET organisation = TRUE, organisation_name = 'Group A', surname = NULL
 WHERE party_id = -1179834;
CALL public.p_audit_initialise(-31698, 'creditor_accounts');
UPDATE public.parties SET organisation_name = 'Group B', foreign_authority_reference = NULL,
       email_2 = 'Excluded' WHERE party_id = -1179834;
UPDATE public.creditor_accounts SET non_uk_bank_detail = NULL WHERE creditor_account_id = -31698;
CALL public.p_audit_finalise(-31698, 'creditor_accounts', 31698::SMALLINT, 'F98-group', 'ACCOUNT_DETAILS');
SELECT ok(pg_temp.matches_audit('F98-group', 'creditor_accounts', -31698, 31698,
    '[[1,"Group A","Group B"],
     [42,"Non-UK Bank","None or not applicable"],
     [47,"Outside",null],
     [50,"Pay",null]]'::JSONB), 'Organisation Minor Creditor excludes foreign reference and records removals');

-- -----------------------------------------------------------------------------
-- Scenario: Check which input error Finalise reports first.
-- Setup: Pass a missing account ID, a missing record type and both unsupported types.
-- Expected: A missing ID takes priority. For invalid types, the error detail shows only the type.
-- -----------------------------------------------------------------------------

SELECT is(pg_temp.failure(NULL, NULL),
    ARRAY['P2001', 'public.p_audit_finalise: Cannot finalise account amendment audit. Associated account ID cannot be null.',
          NULL], 'ID check takes priority');
SELECT is(pg_temp.failure(-1179801, NULL),
    ARRAY['P2002', 'public.p_audit_finalise: Cannot finalise account amendment audit. Invalid record type. Must be respondent_accounts or creditor_accounts.',
          'pi_record_type = <NULL>'], 'Null type has controlled detail');
SELECT is(pg_temp.failure(-1179801, 'creditor_transactions'),
    ARRAY['P2002', 'public.p_audit_finalise: Cannot finalise account amendment audit. Invalid record type. Must be respondent_accounts or creditor_accounts.',
          'pi_record_type = creditor_transactions'], 'Creditor transaction rejected');
SELECT is(pg_temp.failure(-1179801, 'suspense_transactions'),
    ARRAY['P2002', 'public.p_audit_finalise: Cannot finalise account amendment audit. Invalid record type. Must be respondent_accounts or creditor_accounts.',
          'pi_record_type = suspense_transactions'], 'Suspense transaction rejected');

-- -----------------------------------------------------------------------------
-- Scenario: Finalise has already removed the snapshot.
-- Setup: Call Finalise again for each account type without calling Initialise.
-- Expected: Both calls report a missing snapshot.
-- -----------------------------------------------------------------------------

SELECT is(pg_temp.failure(-31698, 'creditor_accounts'),
    ARRAY['P2007', 'public.p_audit_finalise: Cannot finalise account amendment audit. The temporary snapshot table is missing or empty. Call p_audit_initialise before changing the account.',
          'pi_record_type = creditor_accounts'], 'Repeated Creditor call fails');
SELECT is(pg_temp.failure(-1179801, 'respondent_accounts'),
    ARRAY['P2007', 'public.p_audit_finalise: Cannot finalise account amendment audit. The temporary snapshot table is missing or empty. Call p_audit_initialise before changing the account.',
          'pi_record_type = respondent_accounts'], 'Repeated Respondent call fails');

-- -----------------------------------------------------------------------------
-- Scenario: A required ID is missing even though the account has not changed.
-- Setup: Take fresh snapshots and omit one ID per call.
-- Expected: Finalise rejects each call without including any values in the error detail.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-1179801, 'respondent_accounts');
SELECT is(pg_temp.failure(-1179801, 'respondent_accounts', unit_id => NULL),
    ARRAY['P2005', 'public.p_audit_finalise: Cannot finalise account amendment audit. Business Unit ID cannot be null.',
          NULL], 'A null Business Unit ID fails even when the Respondent is unchanged');

CALL public.p_audit_initialise(-31699, 'creditor_accounts');
SELECT is(pg_temp.failure(-31699, 'creditor_accounts', user_id => NULL),
    ARRAY['P2006', 'public.p_audit_finalise: Cannot finalise account amendment audit. User ID cannot be null.',
          NULL], 'A null user ID fails even when the Creditor is unchanged');

-- -----------------------------------------------------------------------------
-- Scenario: The snapshot belongs to another account, has extra rows or is empty.
-- Setup: Reuse the snapshots from the rejected calls above. Request another ID, duplicate a row and empty both tables.
-- Expected: Wrong IDs and extra rows have separate errors. Empty and missing snapshots share one error.
-- -----------------------------------------------------------------------------

SELECT is(pg_temp.failure(-1179802, 'respondent_accounts'),
    ARRAY['P2008', 'public.p_audit_finalise: Cannot finalise account amendment audit. The audit snapshot does not match the supplied account ID.',
          'pi_record_type = respondent_accounts, pi_associated_account_id = -1179802'], 'Wrong Respondent ID');
SELECT is(pg_temp.failure(-31698, 'creditor_accounts'),
    ARRAY['P2008', 'public.p_audit_finalise: Cannot finalise account amendment audit. The audit snapshot does not match the supplied account ID.',
          'pi_record_type = creditor_accounts, pi_associated_account_id = -31698'], 'Wrong Creditor ID');
INSERT INTO pg_temp.temp_respondent_account_amendment_list
SELECT * FROM pg_temp.temp_respondent_account_amendment_list;
SELECT is((pg_temp.failure(-1179801, 'respondent_accounts'))[1], 'P0003',
          'Unexpected multiple snapshot rows retain the native error');
TRUNCATE pg_temp.temp_respondent_account_amendment_list, pg_temp.temp_creditor_account_amendment_list;
SELECT is(pg_temp.failure(-1179801, 'respondent_accounts'),
    ARRAY['P2007', 'public.p_audit_finalise: Cannot finalise account amendment audit. The temporary snapshot table is missing or empty. Call p_audit_initialise before changing the account.',
          'pi_record_type = respondent_accounts'], 'Empty Respondent snapshot');
SELECT is(pg_temp.failure(-31699, 'creditor_accounts'),
    ARRAY['P2007', 'public.p_audit_finalise: Cannot finalise account amendment audit. The temporary snapshot table is missing or empty. Call p_audit_initialise before changing the account.',
          'pi_record_type = creditor_accounts'], 'Empty Creditor snapshot');

-- -----------------------------------------------------------------------------
-- Scenario: The audit view no longer returns the account.
-- Setup: Remove each account's party link after Initialise takes the snapshot.
-- Expected: Finalise reports the missing Respondent or Creditor and includes the requested ID.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-1179801, 'respondent_accounts');
CALL public.p_audit_initialise(-31699, 'creditor_accounts');
DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id = -1179801;
UPDATE public.creditor_accounts SET minor_creditor_party_id = NULL WHERE creditor_account_id = -31699;
SELECT is(pg_temp.failure(-1179801, 'respondent_accounts'),
    ARRAY['P2003', 'public.p_audit_finalise: Cannot finalise account amendment audit. No respondent account found for the supplied ID.',
          'pi_associated_account_id = -1179801'], 'Missing Respondent view row');
SELECT is(pg_temp.failure(-31699, 'creditor_accounts'),
    ARRAY['P2004', 'public.p_audit_finalise: Cannot finalise account amendment audit. No creditor account found for the supplied ID.',
          'pi_associated_account_id = -31699'], 'Missing Creditor view row');
INSERT INTO public.respondent_account_parties (
    respondent_account_party_id, respondent_account_id, associated_account_id, association_type
) VALUES (-1179801, -1179801, -1179831, 'Respondent');
UPDATE public.creditor_accounts SET minor_creditor_party_id = -1179833 WHERE creditor_account_id = -31699;

-- Remove both test snapshots before the next save.
DROP TABLE pg_temp.temp_respondent_account_amendment_list, pg_temp.temp_creditor_account_amendment_list;

-- -----------------------------------------------------------------------------
-- Scenario: Postcode has no field code or has two matching codes.
-- Setup: Change the account comment and postcode. Finalise records the comment first.
-- Expected: The caller rolls back both edits, the version change and the first amendment.
-- -----------------------------------------------------------------------------

CREATE FUNCTION pg_temp.fail_save(ambiguous BOOLEAN)
RETURNS TEXT[] LANGUAGE plpgsql AS $fn$
DECLARE
    v_last    BIGINT := CURRVAL('public.amendment_id_seq');
    v_detail  TEXT;
BEGIN
    BEGIN
        IF ambiguous THEN
            UPDATE public.amendment_fields SET data_item = 'Postcode' WHERE field_code = 3;
        ELSE
            UPDATE public.amendment_fields SET data_item = 'Unmapped' WHERE field_code = 10;
        END IF;
        CALL public.p_audit_initialise(-1179801, 'respondent_accounts');
        UPDATE public.respondent_accounts SET account_comment = 'Must roll back', version_number = version_number + 1
         WHERE respondent_account_id = -1179801;
        UPDATE public.parties SET postcode = 'Fail' WHERE party_id = -1179831;
        CALL public.p_audit_finalise(-1179801, 'respondent_accounts', 31699::SMALLINT, 'F98-fail', 'ACCOUNT_DETAILS');
        RAISE EXCEPTION 'Unexpected successful save';
    EXCEPTION WHEN OTHERS THEN
        IF CURRVAL('public.amendment_id_seq') <> v_last + 1 THEN
            RETURN ARRAY['Expected one earlier insert'];
        END IF;
        GET STACKED DIAGNOSTICS v_detail = PG_EXCEPTION_DETAIL;
        RETURN ARRAY[SQLSTATE, SQLERRM, NULLIF(v_detail, '')];
    END;
END;
$fn$;
CREATE FUNCTION pg_temp.restored() RETURNS BOOLEAN LANGUAGE sql AS $fn$
    SELECT (SELECT account_comment = 'After A' AND version_number = 1
              FROM public.respondent_accounts WHERE respondent_account_id = -1179801)
       AND (SELECT postcode = 'Z10' FROM public.parties WHERE party_id = -1179831)
       AND (SELECT COUNT(*) = 1 FROM public.amendment_fields WHERE data_item = 'Postcode')
       AND NOT EXISTS (SELECT 1 FROM public.amendments WHERE amended_by = 'F98-fail')
       AND TO_REGCLASS('pg_temp.temp_respondent_account_amendment_list') IS NULL;
$fn$;
SELECT is(pg_temp.fail_save(FALSE),
    ARRAY['P2009', 'public.p_audit_finalise: Cannot finalise account amendment audit. No field code was found for the changed item.',
          'data_item = Postcode'], 'Missing mapping identifies only the changed item after one insert');
SELECT ok(pg_temp.restored(), 'Missing mapping rolls back the complete save');
SELECT is((pg_temp.fail_save(TRUE))[1], 'P0003', 'Duplicate mapping fails after one insert');
SELECT ok(pg_temp.restored(), 'Ambiguous mapping rolls back the complete save');

-- -----------------------------------------------------------------------------
-- Scenario: Finalise cannot drop the snapshot.
-- Setup: Create a view that depends on the snapshot and try dropping the table directly.
-- Expected: Finalise returns the same PostgreSQL error code, message and detail as a direct drop.
-- -----------------------------------------------------------------------------

CALL public.p_audit_initialise(-1179801, 'respondent_accounts');
CREATE TEMP VIEW f98_dependency AS
SELECT respondent_account_id FROM pg_temp.temp_respondent_account_amendment_list;
CREATE FUNCTION pg_temp.drop_error() RETURNS TEXT[] LANGUAGE plpgsql AS $fn$
DECLARE
    v_detail TEXT;
BEGIN
    DROP TABLE pg_temp.temp_respondent_account_amendment_list;
    RETURN ARRAY['unexpected success'];
EXCEPTION WHEN OTHERS THEN
    GET STACKED DIAGNOSTICS v_detail = PG_EXCEPTION_DETAIL;
    RETURN ARRAY[SQLSTATE, SQLERRM, NULLIF(v_detail, '')];
END;
$fn$;
UPDATE public.respondent_accounts SET account_comment = 'Transient' WHERE respondent_account_id = -1179801;
WITH control AS MATERIALIZED (
    SELECT pg_temp.drop_error() AS diagnostics
)
SELECT ok(diagnostics[1] = '2BP01'
          AND pg_temp.failure(-1179801, 'respondent_accounts') = diagnostics,
          'Finalise preserves the native dependency error code, message and detail')
  FROM control;
DROP VIEW pg_temp.f98_dependency;
UPDATE public.respondent_accounts SET account_comment = 'After A' WHERE respondent_account_id = -1179801;
DROP TABLE pg_temp.temp_respondent_account_amendment_list;

-- -----------------------------------------------------------------------------
-- Scenario: The caller rolls back after Finalise succeeds.
-- Setup: Change a Creditor's postcode and raise an error after checking the amendment.
-- Expected: Rollback restores the postcode and removes the amendment and snapshot.
-- -----------------------------------------------------------------------------

CREATE FUNCTION pg_temp.later_failure() RETURNS BOOLEAN LANGUAGE plpgsql AS $fn$
BEGIN
    BEGIN
        CALL public.p_audit_initialise(-31698, 'creditor_accounts');
        UPDATE public.parties SET postcode = 'Late' WHERE party_id = -1179834;
        CALL public.p_audit_finalise(-31698, 'creditor_accounts', 31698::SMALLINT, 'F98-late', 'ACCOUNT_DETAILS');
        IF NOT pg_temp.matches_audit('F98-late', 'creditor_accounts', -31698, 31698, '[[10,"M1","Late"]]')
           OR TO_REGCLASS('pg_temp.temp_creditor_account_amendment_list') IS NOT NULL THEN
            RETURN FALSE;
        END IF;
        RAISE EXCEPTION USING ERRCODE = '40001', MESSAGE = 'Synthetic caller rollback';
    EXCEPTION WHEN SQLSTATE '40001' THEN
        RETURN SQLERRM = 'Synthetic caller rollback'
           AND (SELECT postcode = 'M1' FROM public.parties WHERE party_id = -1179834)
           AND NOT EXISTS (SELECT 1 FROM public.amendments WHERE amended_by = 'F98-late')
           AND TO_REGCLASS('pg_temp.temp_creditor_account_amendment_list') IS NULL;
    END;
END;
$fn$;
SELECT ok(pg_temp.later_failure(), 'Backend failure after Creditor finalisation rolls everything back');

-- -----------------------------------------------------------------------------
-- Scenario: Existing audit history stays intact.
-- Setup: Compare the original history and the first 46 amendments with the final rows.
-- Expected: Both sets are unchanged, with 109 new amendments in total and no snapshots.
-- -----------------------------------------------------------------------------

SELECT ok(NOT EXISTS (SELECT * FROM pg_temp.original_audit EXCEPT ALL SELECT * FROM public.amendments)
      AND NOT EXISTS (SELECT * FROM pg_temp.first_batch EXCEPT ALL SELECT * FROM public.amendments)
      AND (SELECT COUNT(*) FROM public.amendments) = (SELECT COUNT(*) + 109 FROM pg_temp.original_audit)
      AND TO_REGCLASS('pg_temp.temp_respondent_account_amendment_list') IS NULL
      AND TO_REGCLASS('pg_temp.temp_creditor_account_amendment_list') IS NULL,
      'Earlier amendments are unchanged and the fixture added exactly 109 amendments');
SELECT * FROM finish();
ROLLBACK;
