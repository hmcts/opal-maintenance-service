/**
 * OPAL Program
 *
 * MODULE      : v_audit_creditor_accounts_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the creditor audit snapshot and current saved values.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 21/12/2026  Chris Larkin  PO-11810      Initial creditor audit view test suite.
 */

-- OPAL-DB-UPGRADE {"id":"v_audit_creditor_accounts.create","candidate":"ddl/V1_87__create_v_audit_creditor_accounts.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_audit_creditor_accounts"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"creditor_audit.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL DateStyle = 'ISO, YMD';
SELECT plan(12);

-- -----------------------------------------------------------------------------
-- Scenario: The ordinary view matches the creditor snapshot.
-- Setup: Read live output attributes in projection order.
-- Expected: The 51 names, positions and native types match the independent TDIA list.
-- -----------------------------------------------------------------------------
SELECT results_eq(
    $actual$
        SELECT a.attnum::integer, a.attname::text COLLATE "default",
               pg_catalog.format_type(a.atttypid, a.atttypmod)
        FROM pg_catalog.pg_attribute a
        JOIN pg_catalog.pg_class c ON c.oid = a.attrelid
        WHERE a.attrelid = 'public.v_audit_creditor_accounts'::regclass
          AND c.relkind = 'v'
          AND a.attnum > 0 AND NOT a.attisdropped
        ORDER BY a.attnum
    $actual$,
    $expected$
        VALUES
            (1, 'creditor_account_id', 'bigint'),
            (2, 'bank_sort_code', 'character varying(6)'),
            (3, 'bank_account_number', 'character varying(10)'),
            (4, 'bank_account_name', 'character varying(18)'),
            (5, 'bank_account_reference', 'character varying(18)'),
            (6, 'non_uk_bank_detail', 'json'),
            (7, 'party_party_id', 'bigint'),
            (8, 'party_organisation_name', 'character varying(80)'),
            (9, 'party_foreign_authority_reference', 'text'),
            (10, 'party_surname', 'character varying(50)'),
            (11, 'party_forenames', 'character varying(50)'),
            (12, 'party_title', 'character varying(20)'),
            (13, 'party_birth_date', 'date'),
            (14, 'party_address_line_1', 'character varying(35)'),
            (15, 'party_address_line_2', 'character varying(35)'),
            (16, 'party_address_line_3', 'character varying(35)'),
            (17, 'party_address_line_4', 'character varying(35)'),
            (18, 'party_address_line_5', 'character varying(35)'),
            (19, 'party_postcode', 'character varying(10)'),
            (20, 'party_country_id', 'bigint'),
            (21, 'party_email_1', 'character varying(80)'),
            (22, 'party_email_2', 'character varying(80)'),
            (23, 'party_restrict_personal_information', 'boolean'),
            (24, 'party_main_telephone_number', 'character varying(35)'),
            (25, 'party_other_telephone_number', 'character varying(35)'),
            (26, 'alias_1_alias_id', 'bigint'),
            (27, 'alias_1_forenames', 'character varying(50)'),
            (28, 'alias_1_surname', 'character varying(50)'),
            (29, 'alias_2_alias_id', 'bigint'),
            (30, 'alias_2_forenames', 'character varying(50)'),
            (31, 'alias_2_surname', 'character varying(50)'),
            (32, 'alias_3_alias_id', 'bigint'),
            (33, 'alias_3_forenames', 'character varying(50)'),
            (34, 'alias_3_surname', 'character varying(50)'),
            (35, 'alias_4_alias_id', 'bigint'),
            (36, 'alias_4_forenames', 'character varying(50)'),
            (37, 'alias_4_surname', 'character varying(50)'),
            (38, 'alias_5_alias_id', 'bigint'),
            (39, 'alias_5_forenames', 'character varying(50)'),
            (40, 'alias_5_surname', 'character varying(50)'),
            (41, 'third_party_third_party_contact_id', 'bigint'),
            (42, 'third_party_name_organisation', 'character varying(40)'),
            (43, 'third_party_relationship', 'character varying(40)'),
            (44, 'third_party_reference', 'character varying(40)'),
            (45, 'third_party_address_line_1', 'character varying(35)'),
            (46, 'third_party_address_line_2', 'character varying(35)'),
            (47, 'third_party_address_line_3', 'character varying(35)'),
            (48, 'third_party_address_line_4', 'character varying(35)'),
            (49, 'third_party_address_line_5', 'character varying(35)'),
            (50, 'third_party_postcode', 'character varying(10)'),
            (51, 'third_party_country', 'bigint')
        ORDER BY 1
    $expected$,
    'the ordered creditor snapshot has the exact 51 columns and PostgreSQL types'
);

-- -----------------------------------------------------------------------------
-- Scenario: Two creditor accounts have distinct party and banking values.
-- Setup: Use explicit synthetic keys and shuffled alias IDs within this transaction.
-- Expected: Native keys detect collisions and no fixture needs a sequence or a seed row.
-- -----------------------------------------------------------------------------

INSERT INTO public.countries (
    country_id,
    cjs_code,
    country_name,
    date_used_from,
    active
) VALUES (
    -1181001,
    31181,
    'Synthetic Country A',
    DATE '2000-01-01',
    true
), (
    -1181002,
    31182,
    'Synthetic Country B',
    DATE '2000-01-01',
    true
);

INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    welsh_language
) VALUES (
    31181,
    'C810',
    'Synthetic Audit Unit',
    'Area',
    false
);

INSERT INTO public.parties (
    party_id,
    organisation,
    surname,
    forenames,
    title,
    birth_date,
    address_line_1,
    address_line_2,
    address_line_3,
    address_line_4,
    address_line_5,
    postcode,
    country_id,
    email_1,
    email_2,
    restrict_personal_information,
    main_telephone_number,
    other_telephone_number,
    account_type
) VALUES (
    -1181011,
    false,
    'PersonA',
    'GivenA',
    'Mx',
    DATE '1980-06-08',
    'A line 1',
    'A line 2',
    'A line 3',
    'A line 4',
    'A line 5',
    'A1 1AA',
    -1181001,
    'a1@example.invalid',
    'a2@example.invalid',
    true,
    '0000011111',
    '0000022222',
    'Minor Creditor'
);

INSERT INTO public.parties (
    party_id,
    organisation,
    organisation_name,
    foreign_authority_reference,
    address_line_1,
    country_id,
    restrict_personal_information,
    account_type
) VALUES (
    -1181012,
    true,
    'Synthetic Organisation B',
    'AUTHB810',
    'B line 1',
    -1181002,
    false,
    'Minor Creditor'
);

INSERT INTO public.third_party_contact (
    third_party_contact_id,
    name_organisation,
    relationship,
    reference,
    address_line_1,
    address_line_2,
    address_line_3,
    address_line_4,
    address_line_5,
    postcode,
    country
) VALUES (
    -1181021,
    'Synthetic Contact C',
    'Representative',
    'CONTACT-C',
    'C line 1',
    'C line 2',
    'C line 3',
    'C line 4',
    'C line 5',
    'C3 3CC',
    -1181002
);

INSERT INTO public.aliases (
    alias_id,
    party_id,
    sequence_number,
    forenames,
    surname
) VALUES (
    -1181055,
    -1181011,
    3,
    'Three',
    'AliasThree'
), (
    -1181052,
    -1181011,
    5,
    'Five',
    'AliasFive'
), (
    -1181054,
    -1181011,
    1,
    'One',
    'AliasOne'
), (
    -1181053,
    -1181011,
    4,
    'Four',
    'AliasFour'
), (
    -1181051,
    -1181011,
    2,
    'Two',
    'AliasTwo'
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
    bank_sort_code,
    bank_account_number,
    bank_account_name,
    bank_account_reference,
    third_party_contact_id
) VALUES (
    -1181031,
    31181,
    'SYNTH-A',
    'MN',
    -1181011,
    false,
    false,
    true,
    '001122',
    '00012345',
    'SYNTH ALPHA',
    'UK-A-REF',
    -1181021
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
    non_uk_bank_detail
) VALUES (
    -1181032,
    31181,
    'SYNTH-B',
    'MN',
    -1181012,
    false,
    false,
    false,
    $bank${
        "account_name" : "SYNTH BETA",
        "bic_or_swift_code" : "SYNTHX11",
        "iban" : "ZZ00SYNTHB0001",
        "payment_reference" : "B-REFERENCE",
        "bank_name" : "Bank B",
        "branch_code_or_sort_code" : "005522",
        "account_number" : "00000888"
    }$bank$::json
);

-- -----------------------------------------------------------------------------
-- Scenario: Select one Applicant by creditor ID with an unrelated account present.
-- Setup: Account A has UK details, five aliases and a contact in another country.
-- Expected: One row contains A's own values and a SQL NULL for the non-UK object.
-- -----------------------------------------------------------------------------
SELECT is(
    (SELECT count(*) FROM public.v_audit_creditor_accounts WHERE creditor_account_id = -1181031),
    1::bigint,
    'selecting account A returns exactly one row'
);

SELECT is(
    (SELECT to_jsonb(v)
     FROM public.v_audit_creditor_accounts v
     WHERE v.creditor_account_id = -1181031 AND v.non_uk_bank_detail IS NULL),
    $row${
      "creditor_account_id": -1181031,
      "bank_sort_code": "001122",
      "bank_account_number": "00012345",
      "bank_account_name": "SYNTH ALPHA",
      "bank_account_reference": "UK-A-REF",
      "non_uk_bank_detail": null,
      "party_party_id": -1181011,
      "party_organisation_name": null,
      "party_foreign_authority_reference": null,
      "party_surname": "PersonA",
      "party_forenames": "GivenA",
      "party_title": "Mx",
      "party_birth_date": "1980-06-08",
      "party_address_line_1": "A line 1",
      "party_address_line_2": "A line 2",
      "party_address_line_3": "A line 3",
      "party_address_line_4": "A line 4",
      "party_address_line_5": "A line 5",
      "party_postcode": "A1 1AA",
      "party_country_id": -1181001,
      "party_email_1": "a1@example.invalid",
      "party_email_2": "a2@example.invalid",
      "party_restrict_personal_information": true,
      "party_main_telephone_number": "0000011111",
      "party_other_telephone_number": "0000022222",
      "alias_1_alias_id": -1181054,
      "alias_1_forenames": "One",
      "alias_1_surname": "AliasOne",
      "alias_2_alias_id": -1181051,
      "alias_2_forenames": "Two",
      "alias_2_surname": "AliasTwo",
      "alias_3_alias_id": -1181055,
      "alias_3_forenames": "Three",
      "alias_3_surname": "AliasThree",
      "alias_4_alias_id": -1181053,
      "alias_4_forenames": "Four",
      "alias_4_surname": "AliasFour",
      "alias_5_alias_id": -1181052,
      "alias_5_forenames": "Five",
      "alias_5_surname": "AliasFive",
      "third_party_third_party_contact_id": -1181021,
      "third_party_name_organisation": "Synthetic Contact C",
      "third_party_relationship": "Representative",
      "third_party_reference": "CONTACT-C",
      "third_party_address_line_1": "C line 1",
      "third_party_address_line_2": "C line 2",
      "third_party_address_line_3": "C line 3",
      "third_party_address_line_4": "C line 4",
      "third_party_address_line_5": "C line 5",
      "third_party_postcode": "C3 3CC",
      "third_party_country": -1181002
    }$row$::jsonb,
    'all individual, UK, alias and contact fields belong to account A'
);

-- -----------------------------------------------------------------------------
-- Scenario: An organisation has non-UK details and no aliases or contact.
-- Setup: Account B holds a foreign authority reference and seven properties in spaced JSON.
-- Expected: B keeps each property, the original JSON text and NULLs for absent groups.
-- -----------------------------------------------------------------------------
SELECT is(
    (SELECT to_jsonb(v)
     FROM public.v_audit_creditor_accounts v
     WHERE v.creditor_account_id = -1181032),
    $row${
      "creditor_account_id": -1181032,
      "bank_sort_code": null,
      "bank_account_number": null,
      "bank_account_name": null,
      "bank_account_reference": null,
      "non_uk_bank_detail": {
        "account_name": "SYNTH BETA",
        "bic_or_swift_code": "SYNTHX11",
        "iban": "ZZ00SYNTHB0001",
        "payment_reference": "B-REFERENCE",
        "bank_name": "Bank B",
        "branch_code_or_sort_code": "005522",
        "account_number": "00000888"
      },
      "party_party_id": -1181012,
      "party_organisation_name": "Synthetic Organisation B",
      "party_foreign_authority_reference": "AUTHB810",
      "party_surname": null,
      "party_forenames": null,
      "party_title": null,
      "party_birth_date": null,
      "party_address_line_1": "B line 1",
      "party_address_line_2": null,
      "party_address_line_3": null,
      "party_address_line_4": null,
      "party_address_line_5": null,
      "party_postcode": null,
      "party_country_id": -1181002,
      "party_email_1": null,
      "party_email_2": null,
      "party_restrict_personal_information": false,
      "party_main_telephone_number": null,
      "party_other_telephone_number": null,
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
      "alias_5_surname": null,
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
    }$row$::jsonb,
    'account B keeps the organisation, foreign authority and all seven non-UK values'
);

-- JSONB equality above checks values. The text comparison also detects reserialisation.
SELECT is(
    (SELECT non_uk_bank_detail::text FROM public.v_audit_creditor_accounts
     WHERE creditor_account_id = -1181032),
    (SELECT non_uk_bank_detail::text FROM public.creditor_accounts
     WHERE creditor_account_id = -1181032),
    'the original non-UK JSON text survives unchanged'
);

-- -----------------------------------------------------------------------------
-- Scenario: An unknown creditor is requested.
-- Setup: Use an ID outside the two fixture accounts.
-- Expected: No audit row is supplied.
-- -----------------------------------------------------------------------------
SELECT is(
    (SELECT count(*) FROM public.v_audit_creditor_accounts WHERE creditor_account_id = -1181099),
    0::bigint,
    'an absent account ID returns no rows'
);

-- -----------------------------------------------------------------------------
-- Scenario: Saved alias positions have gaps.
-- Setup: Remove only A's positions two and four, leaving the contact in place.
-- Expected: IDs and names in slots one, three and five stay put. Both missing triples are NULL.
-- -----------------------------------------------------------------------------
DELETE FROM public.aliases
WHERE party_id = -1181011 AND sequence_number IN (2, 4);

SELECT is(
    (SELECT jsonb_build_array(
         alias_1_alias_id, alias_1_forenames, alias_1_surname,
         alias_2_alias_id, alias_2_forenames, alias_2_surname,
         alias_3_alias_id, alias_3_forenames, alias_3_surname,
         alias_4_alias_id, alias_4_forenames, alias_4_surname,
         alias_5_alias_id, alias_5_forenames, alias_5_surname,
         third_party_third_party_contact_id)
     FROM public.v_audit_creditor_accounts WHERE creditor_account_id = -1181031),
    '[-1181054,"One","AliasOne",null,null,null,-1181055,"Three","AliasThree",
      null,null,null,-1181052,"Five","AliasFive",-1181021]'::jsonb,
    'alias gaps leave later identities, names and the contact in place'
);

-- -----------------------------------------------------------------------------
-- Scenario: An amendment changes fields on all four sources.
-- Setup: Edit A's UK reference, main phone, third alias and contact reference.
-- Expected: A fresh read sees the edits, the same alias ID and the unchanged other phone.
-- -----------------------------------------------------------------------------
UPDATE public.creditor_accounts SET bank_account_reference = 'UK-A-EDIT'
WHERE creditor_account_id = -1181031;
UPDATE public.parties SET main_telephone_number = '0000033333'
WHERE party_id = -1181011;
UPDATE public.aliases SET surname = 'EditedThree'
WHERE alias_id = -1181055;
UPDATE public.third_party_contact SET reference = 'CONTACT-EDIT'
WHERE third_party_contact_id = -1181021;

SELECT is(
    (SELECT jsonb_build_array(
         bank_account_reference, party_main_telephone_number, party_other_telephone_number,
         alias_3_alias_id, alias_3_surname, third_party_reference)
     FROM public.v_audit_creditor_accounts WHERE creditor_account_id = -1181031),
    '["UK-A-EDIT","0000033333","0000022222",-1181055,"EditedThree","CONTACT-EDIT"]'::jsonb,
    'a second read reflects current values from all four sources'
);

-- -----------------------------------------------------------------------------
-- Scenario: An Applicant loses the optional third-party link.
-- Setup: Clear only A's contact FK, leaving the contact record and aliases intact.
-- Expected: All eleven contact outputs become NULL and the selected row still has slot three.
-- -----------------------------------------------------------------------------
UPDATE public.creditor_accounts SET third_party_contact_id = NULL
WHERE creditor_account_id = -1181031;

SELECT is(
    (SELECT count(*) FROM public.v_audit_creditor_accounts
     WHERE creditor_account_id = -1181031
       AND alias_3_alias_id = -1181055
       AND bank_account_reference = 'UK-A-EDIT'
       AND ROW(third_party_third_party_contact_id, third_party_name_organisation,
               third_party_relationship, third_party_reference, third_party_address_line_1,
               third_party_address_line_2, third_party_address_line_3, third_party_address_line_4,
               third_party_address_line_5, third_party_postcode, third_party_country) IS NULL),
    1::bigint,
    'unlinking a contact clears the contact group and preserves the account'
);

-- -----------------------------------------------------------------------------
-- Scenario: Neither banking group is present.
-- Setup: Remove B's non-UK JSON. The four UK fields were already NULL.
-- Expected: One row retains B's party and provides five SQL NULLs to the finaliser.
-- -----------------------------------------------------------------------------
UPDATE public.creditor_accounts SET non_uk_bank_detail = NULL
WHERE creditor_account_id = -1181032;

SELECT is(
    (SELECT count(*) FROM public.v_audit_creditor_accounts
     WHERE creditor_account_id = -1181032 AND party_party_id = -1181012
       AND party_organisation_name = 'Synthetic Organisation B'
       AND ROW(bank_sort_code, bank_account_number, bank_account_name,
               bank_account_reference, non_uk_bank_detail) IS NULL),
    1::bigint,
    'the no-bank case retains the account and returns the five saved NULLs'
);

-- -----------------------------------------------------------------------------
-- Scenario: Account type controls inclusion even when a party can be joined.
-- Setup: Change only each test discriminator, deliberately keeping the existing party FKs.
-- Expected: The MJ and CF controls disappear. These are synthetic filter probes only.
-- -----------------------------------------------------------------------------
UPDATE public.creditor_accounts SET creditor_account_type = 'MJ'
WHERE creditor_account_id = -1181031;
UPDATE public.creditor_accounts SET creditor_account_type = 'CF'
WHERE creditor_account_id = -1181032;

SELECT is(
    (SELECT count(*) FROM public.v_audit_creditor_accounts WHERE creditor_account_id = -1181031),
    0::bigint,
    'a Major Creditor is outside the view'
);

SELECT is(
    (SELECT count(*) FROM public.v_audit_creditor_accounts WHERE creditor_account_id = -1181032),
    0::bigint,
    'a Central Fund account is outside the view'
);

SELECT * FROM finish();
ROLLBACK;
