/**
 * OPAL Program
 *
 * MODULE      : v_audit_respondent_accounts_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the Respondent audit snapshot.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 16/12/2026  Chris Larkin  PO-11811      Initial Respondent audit view test suite.
 */

-- OPAL-DB-UPGRADE {"id":"v_audit_respondent_accounts.create","candidate":"ddl/V1_84__create_v_audit_respondent_accounts.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_audit_respondent_accounts"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"respondent_audit.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';
SELECT plan(14);

-- -----------------------------------------------------------------------------
-- Scenario: Match the complete TDIA snapshot.
-- Setup: Read the migrated catalogue in ordinal order.
-- Expected: Exactly the listed columns, including the restriction flag.
-- Both excluded free-text fields have fixture values and must stay out of the view.
-- -----------------------------------------------------------------------------
SELECT is((SELECT relkind::text FROM pg_class
           WHERE oid = 'public.v_audit_respondent_accounts'::regclass),
          'v', 'ordinary Respondent audit view');

SELECT is(
    (SELECT array_agg(attname::text || ' ' || format_type(atttypid, atttypmod) ORDER BY attnum)
     FROM pg_attribute
     WHERE attrelid = 'public.v_audit_respondent_accounts'::regclass
       AND attnum > 0 AND NOT attisdropped),
    ARRAY[
        'respondent_account_id bigint',
        'casefile_type t_casefile_type_enum',
        'account_comment text',
        'remo_reference character varying(20)',
        'ca_reference character varying(50)',
        'central_authority_id bigint',
        'party_party_id bigint',
        'party_surname character varying(50)',
        'party_forenames character varying(50)',
        'party_title character varying(20)',
        'party_birth_date date',
        'party_national_insurance_number character varying(10)',
        'party_address_line_1 character varying(35)',
        'party_address_line_2 character varying(35)',
        'party_address_line_3 character varying(35)',
        'party_address_line_4 character varying(35)',
        'party_address_line_5 character varying(35)',
        'party_postcode character varying(10)',
        'party_country_id bigint',
        'party_email_1 character varying(80)',
        'party_email_2 character varying(80)',
        'party_restrict_personal_information boolean',
        'party_main_telephone_number character varying(35)',
        'party_other_telephone_number character varying(35)',
        'alias_1_alias_id bigint',
        'alias_1_forenames character varying(50)',
        'alias_1_surname character varying(50)',
        'alias_2_alias_id bigint',
        'alias_2_forenames character varying(50)',
        'alias_2_surname character varying(50)',
        'alias_3_alias_id bigint',
        'alias_3_forenames character varying(50)',
        'alias_3_surname character varying(50)',
        'alias_4_alias_id bigint',
        'alias_4_forenames character varying(50)',
        'alias_4_surname character varying(50)',
        'alias_5_alias_id bigint',
        'alias_5_forenames character varying(50)',
        'alias_5_surname character varying(50)',
        'debtor_detail_id bigint',
        'employer_name character varying(50)',
        'employer_address_line_1 character varying(35)',
        'employer_address_line_2 character varying(35)',
        'employer_address_line_3 character varying(35)',
        'employer_address_line_4 character varying(35)',
        'employer_address_line_5 character varying(35)',
        'employer_postcode character varying(10)',
        'employer_country_id bigint',
        'employee_reference character varying(35)',
        'employer_telephone character varying(35)',
        'employer_email character varying(80)',
        'third_party_third_party_contact_id bigint',
        'third_party_name_organisation character varying(40)',
        'third_party_relationship character varying(40)',
        'third_party_reference character varying(40)',
        'third_party_address_line_1 character varying(35)',
        'third_party_address_line_2 character varying(35)',
        'third_party_address_line_3 character varying(35)',
        'third_party_address_line_4 character varying(35)',
        'third_party_address_line_5 character varying(35)',
        'third_party_postcode character varying(10)',
        'third_party_country bigint'
    ], 'snapshot column order and types');

-- -----------------------------------------------------------------------------
-- Scenario: Two accounts with distinct values, authorities and aliases.
-- Setup: Use explicit synthetic keys. Account B has an unknown casefile type,
-- as permitted for migrated accounts.
-- Expected: Reserved-key collisions abort setup. The missing-account sentinel is unused.
-- -----------------------------------------------------------------------------
DO $fixture$
BEGIN
    IF EXISTS (SELECT FROM public.respondent_accounts WHERE respondent_account_id = -1181999) THEN
        RAISE EXCEPTION 'Absent account fixture ID is already in use';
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
    31811,
    'A811',
    'Audit test unit',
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
    31811,
    'RA811',
    'Audit test application',
    'Synthetic',
    true,
    '2026-01-01'
);

INSERT INTO public.countries (
    country_id,
    cjs_code,
    country_name,
    date_used_from,
    active
) VALUES (
    -1181160,
    31811,
    'Audit country 0',
    '2026-01-01',
    true
), (
    -1181161,
    31812,
    'Audit country 1',
    '2026-01-01',
    true
), (
    -1181162,
    31813,
    'Audit country 2',
    '2026-01-01',
    true
);

INSERT INTO public.parties (
    party_id,
    surname,
    forenames,
    title,
    birth_date,
    national_insurance_number,
    postcode,
    country_id,
    email_1,
    email_2,
    restrict_personal_information,
    restriction_reason,
    main_telephone_number,
    other_telephone_number,
    address_line_1,
    address_line_2,
    address_line_3,
    address_line_4,
    address_line_5,
    organisation,
    account_type
) VALUES (
    -1181110,
    'Surname A',
    'Forenames A',
    'Title A',
    '1980-01-01',
    'TESTA',
    'P-A',
    -1181160,
    'A1@example.invalid',
    'A2@example.invalid',
    true,
    'Reason A',
    'Main A',
    'Other A',
    'Party A 1',
    'Party A 2',
    'Party A 3',
    'Party A 4',
    'Party A 5',
    false,
    'Respondent'
), (
    -1181111,
    'Surname B',
    'Forenames B',
    'Title B',
    '1991-02-02',
    'TESTB',
    'P-B',
    -1181160,
    'B1@example.invalid',
    'B2@example.invalid',
    false,
    'Reason B',
    'Main B',
    'Other B',
    'Party B 1',
    'Party B 2',
    'Party B 3',
    'Party B 4',
    'Party B 5',
    false,
    'Respondent'
);

INSERT INTO public.debtor_detail (
    debtor_detail_id,
    employer_name,
    employer_postcode,
    employer_country_id,
    employee_reference,
    employer_telephone,
    employer_email,
    other_personal_information,
    employer_address_line_1,
    employer_address_line_2,
    employer_address_line_3,
    employer_address_line_4,
    employer_address_line_5
) VALUES (
    -1181120,
    'Employer A',
    'E-A',
    -1181161,
    'Employee A',
    'Employer phone A',
    'employerA@example.invalid',
    'Additional A',
    'Employer A 1',
    'Employer A 2',
    'Employer A 3',
    'Employer A 4',
    'Employer A 5'
), (
    -1181121,
    'Employer B',
    'E-B',
    -1181161,
    'Employee B',
    'Employer phone B',
    'employerB@example.invalid',
    'Additional B',
    'Employer B 1',
    'Employer B 2',
    'Employer B 3',
    'Employer B 4',
    'Employer B 5'
);

INSERT INTO public.third_party_contact (
    third_party_contact_id,
    name_organisation,
    relationship,
    reference,
    postcode,
    country,
    address_line_1,
    address_line_2,
    address_line_3,
    address_line_4,
    address_line_5
) VALUES (
    -1181130,
    'Contact A',
    'Relation A',
    'Contact ref A',
    'T-A',
    -1181162,
    'Contact A 1',
    'Contact A 2',
    'Contact A 3',
    'Contact A 4',
    'Contact A 5'
), (
    -1181131,
    'Contact B',
    'Relation B',
    'Contact ref B',
    'T-B',
    -1181162,
    'Contact B 1',
    'Contact B 2',
    'Contact B 3',
    'Contact B 4',
    'Contact B 5'
);

INSERT INTO public.major_creditors (
    major_creditor_id,
    business_unit_id,
    major_creditor_code,
    name,
    address_line_1,
    active,
    central_authority
) VALUES (
    -1181140,
    31811,
    'A811',
    'Authority A',
    'Authority road A',
    true,
    true
), (
    -1181141,
    31811,
    'B811',
    'Authority B',
    'Authority road B',
    true,
    true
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
    account_comment,
    remo_reference,
    ca_reference,
    debtor_detail_id,
    third_party_contact_id
) VALUES (
    -1181100,
    31811,
    'Audit-A',
    31811,
    0,
    0,
    0,
    'Weekly',
    0,
    'L',
    '2026-01-01',
    '2026-01-01',
    false,
    0,
    0,
    'REMO In',
    false,
    'None',
    'Court',
    1,
    'Comment A',
    'REMO-A',
    'CA-A',
    -1181120,
    -1181130
), (
    -1181101,
    31811,
    'Audit-B',
    31811,
    0,
    0,
    0,
    'Weekly',
    0,
    'L',
    '2026-01-01',
    '2026-01-01',
    false,
    0,
    0,
    NULL,
    false,
    'None',
    'Court',
    1,
    'Comment B',
    'REMO-B',
    'CA-B',
    -1181121,
    -1181131
);

INSERT INTO public.aliases (
    alias_id,
    party_id,
    sequence_number,
    forenames,
    surname
) VALUES (
    -1181200,
    -1181110,
    5,
    'Alias A5',
    'Surname A5'
), (
    -1181202,
    -1181110,
    2,
    'Alias A2',
    'Surname A2'
), (
    -1181206,
    -1181110,
    1,
    'Alias A1',
    'Surname A1'
), (
    -1181204,
    -1181110,
    4,
    'Alias A4',
    'Surname A4'
), (
    -1181208,
    -1181110,
    3,
    'Alias A3',
    'Surname A3'
), (
    -1181201,
    -1181111,
    5,
    'Alias B5',
    'Surname B5'
), (
    -1181203,
    -1181111,
    2,
    'Alias B2',
    'Surname B2'
), (
    -1181207,
    -1181111,
    1,
    'Alias B1',
    'Surname B1'
), (
    -1181205,
    -1181111,
    4,
    'Alias B4',
    'Surname B4'
), (
    -1181209,
    -1181111,
    3,
    'Alias B3',
    'Surname B3'
);

INSERT INTO public.parties (
    party_id,
    organisation,
    surname,
    address_line_1,
    restrict_personal_information,
    country_id,
    account_type
) VALUES (
    -1181150,
    false,
    'Applicant',
    'Applicant road',
    false,
    -1181160,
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
) VALUES (
    -1181111,
    31811,
    'Audit-applicant',
    'MN',
    -1181150,
    false,
    false,
    false,
    1
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    associated_account_id,
    association_type
) VALUES (
    -1181300,
    -1181100,
    -1181110,
    'Respondent'
), (
    -1181301,
    -1181101,
    -1181111,
    'Respondent'
), (
    -1181302,
    -1181100,
    -1181140,
    'Central Authority'
), (
    -1181303,
    -1181101,
    -1181141,
    'Central Authority'
), (
    -1181304,
    -1181100,
    -1181111,
    'Applicant'
);

-- Fixed expected rows, independent of the migrated view at runtime.
CREATE TEMP TABLE expected_snapshot (account_id bigint PRIMARY KEY, snapshot jsonb);
INSERT INTO expected_snapshot VALUES
    (
        -1181100,
        $expected$
{
  "respondent_account_id": -1181100,
  "casefile_type": "REMO In",
  "account_comment": "Comment A",
  "remo_reference": "REMO-A",
  "ca_reference": "CA-A",
  "central_authority_id": -1181140,
  "party_party_id": -1181110,
  "party_surname": "Surname A",
  "party_forenames": "Forenames A",
  "party_title": "Title A",
  "party_birth_date": "1980-01-01",
  "party_national_insurance_number": "TESTA",
  "party_address_line_1": "Party A 1",
  "party_address_line_2": "Party A 2",
  "party_address_line_3": "Party A 3",
  "party_address_line_4": "Party A 4",
  "party_address_line_5": "Party A 5",
  "party_postcode": "P-A",
  "party_country_id": -1181160,
  "party_email_1": "A1@example.invalid",
  "party_email_2": "A2@example.invalid",
  "party_restrict_personal_information": true,
  "party_main_telephone_number": "Main A",
  "party_other_telephone_number": "Other A",
  "alias_1_alias_id": -1181206,
  "alias_1_forenames": "Alias A1",
  "alias_1_surname": "Surname A1",
  "alias_2_alias_id": -1181202,
  "alias_2_forenames": "Alias A2",
  "alias_2_surname": "Surname A2",
  "alias_3_alias_id": -1181208,
  "alias_3_forenames": "Alias A3",
  "alias_3_surname": "Surname A3",
  "alias_4_alias_id": -1181204,
  "alias_4_forenames": "Alias A4",
  "alias_4_surname": "Surname A4",
  "alias_5_alias_id": -1181200,
  "alias_5_forenames": "Alias A5",
  "alias_5_surname": "Surname A5",
  "debtor_detail_id": -1181120,
  "employer_name": "Employer A",
  "employer_address_line_1": "Employer A 1",
  "employer_address_line_2": "Employer A 2",
  "employer_address_line_3": "Employer A 3",
  "employer_address_line_4": "Employer A 4",
  "employer_address_line_5": "Employer A 5",
  "employer_postcode": "E-A",
  "employer_country_id": -1181161,
  "employee_reference": "Employee A",
  "employer_telephone": "Employer phone A",
  "employer_email": "employerA@example.invalid",
  "third_party_third_party_contact_id": -1181130,
  "third_party_name_organisation": "Contact A",
  "third_party_relationship": "Relation A",
  "third_party_reference": "Contact ref A",
  "third_party_address_line_1": "Contact A 1",
  "third_party_address_line_2": "Contact A 2",
  "third_party_address_line_3": "Contact A 3",
  "third_party_address_line_4": "Contact A 4",
  "third_party_address_line_5": "Contact A 5",
  "third_party_postcode": "T-A",
  "third_party_country": -1181162
}
$expected$::jsonb
    ),
    (
        -1181101,
        $expected$
{
  "respondent_account_id": -1181101,
  "casefile_type": null,
  "account_comment": "Comment B",
  "remo_reference": "REMO-B",
  "ca_reference": "CA-B",
  "central_authority_id": -1181141,
  "party_party_id": -1181111,
  "party_surname": "Surname B",
  "party_forenames": "Forenames B",
  "party_title": "Title B",
  "party_birth_date": "1991-02-02",
  "party_national_insurance_number": "TESTB",
  "party_address_line_1": "Party B 1",
  "party_address_line_2": "Party B 2",
  "party_address_line_3": "Party B 3",
  "party_address_line_4": "Party B 4",
  "party_address_line_5": "Party B 5",
  "party_postcode": "P-B",
  "party_country_id": -1181160,
  "party_email_1": "B1@example.invalid",
  "party_email_2": "B2@example.invalid",
  "party_restrict_personal_information": false,
  "party_main_telephone_number": "Main B",
  "party_other_telephone_number": "Other B",
  "alias_1_alias_id": -1181207,
  "alias_1_forenames": "Alias B1",
  "alias_1_surname": "Surname B1",
  "alias_2_alias_id": -1181203,
  "alias_2_forenames": "Alias B2",
  "alias_2_surname": "Surname B2",
  "alias_3_alias_id": -1181209,
  "alias_3_forenames": "Alias B3",
  "alias_3_surname": "Surname B3",
  "alias_4_alias_id": -1181205,
  "alias_4_forenames": "Alias B4",
  "alias_4_surname": "Surname B4",
  "alias_5_alias_id": -1181201,
  "alias_5_forenames": "Alias B5",
  "alias_5_surname": "Surname B5",
  "debtor_detail_id": -1181121,
  "employer_name": "Employer B",
  "employer_address_line_1": "Employer B 1",
  "employer_address_line_2": "Employer B 2",
  "employer_address_line_3": "Employer B 3",
  "employer_address_line_4": "Employer B 4",
  "employer_address_line_5": "Employer B 5",
  "employer_postcode": "E-B",
  "employer_country_id": -1181161,
  "employee_reference": "Employee B",
  "employer_telephone": "Employer phone B",
  "employer_email": "employerB@example.invalid",
  "third_party_third_party_contact_id": -1181131,
  "third_party_name_organisation": "Contact B",
  "third_party_relationship": "Relation B",
  "third_party_reference": "Contact ref B",
  "third_party_address_line_1": "Contact B 1",
  "third_party_address_line_2": "Contact B 2",
  "third_party_address_line_3": "Contact B 3",
  "third_party_address_line_4": "Contact B 4",
  "third_party_address_line_5": "Contact B 5",
  "third_party_postcode": "T-B",
  "third_party_country": -1181162
}
$expected$::jsonb
    );

-- Require a single row for the requested account. A second row makes the
-- scalar subquery fail, and an absent row yields SQL NULL.
CREATE FUNCTION pg_temp.audit_row(wanted bigint) RETURNS jsonb
LANGUAGE sql STABLE AS $$
    SELECT (SELECT to_jsonb(v) FROM public.v_audit_respondent_accounts v
            WHERE v.respondent_account_id = wanted)
$$;

-- -----------------------------------------------------------------------------
-- Scenario: IDs and contact values remain isolated across accounts and roles.
-- Setup: A has both an Applicant link and a Central Authority link. Its
-- Applicant target ID also happens to be B's party ID in the other ID domain.
-- Expected: Each requested before-image equals its entire expected record.
-- -----------------------------------------------------------------------------
SELECT is(pg_temp.audit_row(account_id), snapshot, 'full before-image for account ' || account_id)
FROM expected_snapshot ORDER BY account_id;

-- -----------------------------------------------------------------------------
-- Scenario: A requested account does not exist.
-- Setup: Use the sentinel ID checked before fixture creation.
-- Expected: The scalar query returns SQL NULL.
-- -----------------------------------------------------------------------------
SELECT is(pg_temp.audit_row(-1181999), NULL::jsonb, 'absent account has no row');

-- -----------------------------------------------------------------------------
-- Scenario: The view reads current values each time.
-- Setup: Amend only the first account's comment.
-- Expected: Its new comment is visible and every other audit value is preserved.
-- -----------------------------------------------------------------------------
UPDATE public.respondent_accounts SET account_comment = 'Amended A'
WHERE respondent_account_id = -1181100;
UPDATE expected_snapshot SET snapshot = snapshot || '{"account_comment":"Amended A"}'::jsonb
WHERE account_id = -1181100;
SELECT is(pg_temp.audit_row(account_id), snapshot, 'current account values after amendment')
FROM expected_snapshot WHERE account_id = -1181100;

-- -----------------------------------------------------------------------------
-- Scenario: Removing a middle alias preserves the other four positions.
-- Setup: Remove slot two only.
-- Expected: Its three values become NULL and later aliases retain their IDs and names.
-- -----------------------------------------------------------------------------
DELETE FROM public.aliases WHERE party_id = -1181110 AND sequence_number = 2;
UPDATE expected_snapshot SET snapshot = snapshot ||
    '{"alias_2_alias_id":null,"alias_2_forenames":null,"alias_2_surname":null}'::jsonb
WHERE account_id = -1181100;
SELECT is(pg_temp.audit_row(account_id), snapshot, 'slot two stays empty')
FROM expected_snapshot WHERE account_id = -1181100;

-- -----------------------------------------------------------------------------
-- Scenario: Employment and third party are independently optional.
-- Setup: Clear each pointer in turn, with the other optional links still populated.
-- Expected: The account, authority and unrelated optional group survive each read.
-- -----------------------------------------------------------------------------
UPDATE public.respondent_accounts SET debtor_detail_id = NULL WHERE respondent_account_id = -1181100;
SELECT is(
    (SELECT ARRAY[debtor_detail_id, third_party_third_party_contact_id, central_authority_id]
     FROM public.v_audit_respondent_accounts WHERE respondent_account_id = -1181100),
    ARRAY[NULL, -1181130, -1181140]::bigint[], 'third party and authority survive missing employment');

UPDATE public.respondent_accounts SET debtor_detail_id = -1181120, third_party_contact_id = NULL
WHERE respondent_account_id = -1181100;
SELECT is(
    (SELECT ARRAY[debtor_detail_id, third_party_third_party_contact_id, central_authority_id]
     FROM public.v_audit_respondent_accounts WHERE respondent_account_id = -1181100),
    ARRAY[-1181120, NULL, -1181140]::bigint[], 'employment and authority survive missing third party');
UPDATE public.respondent_accounts SET third_party_contact_id = -1181130 WHERE respondent_account_id = -1181100;

-- -----------------------------------------------------------------------------
-- Scenario: Optional authority is absent
-- Setup: Remove A’s Central Authority link.
-- Expected: Both account references, employment, third party and alias slots survive.
-- -----------------------------------------------------------------------------
DELETE FROM public.respondent_account_parties
WHERE respondent_account_id = -1181100 AND association_type = 'Central Authority';
UPDATE expected_snapshot SET snapshot = snapshot || $nulls$
{
  "central_authority_id": null
}
$nulls$::jsonb WHERE account_id = -1181100;
SELECT is(pg_temp.audit_row(account_id), snapshot, 'Optional authority is absent')
FROM expected_snapshot WHERE account_id = -1181100;

-- -----------------------------------------------------------------------------
-- Scenario: Optional employment is absent
-- Setup: Clear the employment pointer on A.
-- Expected: Only the debtor-detail fields change in the current snapshot.
-- -----------------------------------------------------------------------------
UPDATE public.respondent_accounts SET debtor_detail_id = NULL WHERE respondent_account_id = -1181100;
UPDATE expected_snapshot SET snapshot = snapshot || $nulls$
{
  "debtor_detail_id": null,
  "employer_name": null,
  "employer_address_line_1": null,
  "employer_address_line_2": null,
  "employer_address_line_3": null,
  "employer_address_line_4": null,
  "employer_address_line_5": null,
  "employer_postcode": null,
  "employer_country_id": null,
  "employee_reference": null,
  "employer_telephone": null,
  "employer_email": null
}
$nulls$::jsonb WHERE account_id = -1181100;
SELECT is(pg_temp.audit_row(account_id), snapshot, 'Optional employment is absent')
FROM expected_snapshot WHERE account_id = -1181100;

-- -----------------------------------------------------------------------------
-- Scenario: All optional relationships are absent
-- Setup: Clear the third-party pointer on A.
-- Expected: A still returns one row and its two authority references remain available.
-- -----------------------------------------------------------------------------
UPDATE public.respondent_accounts SET third_party_contact_id = NULL WHERE respondent_account_id = -1181100;
UPDATE expected_snapshot SET snapshot = snapshot || $nulls$
{
  "third_party_third_party_contact_id": null,
  "third_party_name_organisation": null,
  "third_party_relationship": null,
  "third_party_reference": null,
  "third_party_address_line_1": null,
  "third_party_address_line_2": null,
  "third_party_address_line_3": null,
  "third_party_address_line_4": null,
  "third_party_address_line_5": null,
  "third_party_postcode": null,
  "third_party_country": null
}
$nulls$::jsonb WHERE account_id = -1181100;
SELECT is(pg_temp.audit_row(account_id), snapshot, 'All optional relationships are absent')
FROM expected_snapshot WHERE account_id = -1181100;

-- -----------------------------------------------------------------------------
-- Scenario: No aliases remain
-- Setup: Remove A’s remaining aliases.
-- Expected: All fifteen alias fields are NULL and the account survives.
-- -----------------------------------------------------------------------------
DELETE FROM public.aliases WHERE party_id = -1181110;
UPDATE expected_snapshot SET snapshot = snapshot || $nulls$
{
  "alias_1_alias_id": null,
  "alias_1_forenames": null,
  "alias_1_surname": null,
  "alias_2_alias_id": null,
  "alias_2_forenames": null,
  "alias_2_surname": null,
  "alias_3_alias_id": null,
  "alias_3_forenames": null,
  "alias_3_surname": null,
  "alias_4_alias_id": null,
  "alias_4_forenames": null,
  "alias_4_surname": null,
  "alias_5_alias_id": null,
  "alias_5_forenames": null,
  "alias_5_surname": null
}
$nulls$::jsonb WHERE account_id = -1181100;
SELECT is(pg_temp.audit_row(account_id), snapshot, 'No aliases remain')
FROM expected_snapshot WHERE account_id = -1181100;

-- -----------------------------------------------------------------------------
-- Scenario: Changes to A leave B untouched.
-- Setup: Read B after clearing A's optional relationships and aliases.
-- Expected: Every field still matches the original before-image for B.
-- -----------------------------------------------------------------------------
SELECT is(pg_temp.audit_row(account_id), snapshot, 'B retains every contact and authority value')
FROM expected_snapshot WHERE account_id = -1181101;

SELECT * FROM finish();
ROLLBACK;
