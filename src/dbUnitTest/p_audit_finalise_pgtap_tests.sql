/**
 * OPAL Program
 *
 * MODULE      : p_audit_finalise_pgtap_tests.sql
 * DESCRIPTION : Verify provisional Respondent amendment values, catalogue failures and caller atomicity.
 *
 * CHANGE HISTORY:
 * Date        Author    Ticket    Nature of Change
 * ----------  --------  --------  ----------------------------------------
 * 30/11/2026  tonymort  PO-11786  Initial provisional audit provider test coverage.
 * 03/12/2026  tonymort  PO-11801  Cover case-information business items and removals.
 * 14/12/2026  tonymort  PO-11792  Cover creditor banking items, failures and removals.
 */

\set ON_ERROR_STOP 1
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';
SET LOCAL statement_timeout = '30s';
ALTER TABLE public.parties
    ADD COLUMN IF NOT EXISTS main_telephone_number VARCHAR(35),
    ADD COLUMN IF NOT EXISTS other_telephone_number VARCHAR(35);
\ir respondent_account_audit_fixture.sql

INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
VALUES (930021, 31013, 'United Kingdom', DATE '2000-01-01', true),
       (930022, 31014, 'France', DATE '2000-01-01', true);
INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, opal_domain, welsh_language)
VALUES (31003, 'P786', 'West Midlands test unit', 'Accounting Division', 'MAINTENANCE', false);
INSERT INTO public.maintenance_applications
    (application_id, application_code, application_title, application_group, active, date_used_from)
VALUES (31003, 'P11786', 'Account amendment test application', 'Test', true, DATE '2026-01-01');
INSERT INTO public.debtor_detail
    (debtor_detail_id, employer_name, employer_address_line_1, employer_postcode, employer_country_id,
     employee_reference, employer_email, employer_telephone, other_personal_information)
VALUES (930301, 'Westbrook Engineering Ltd', 'Unit 5 Riverside Business Park', 'B24 9QR', 930021,
        'EMP-04217', 'payroll.westbrook@example.com', '01632 960042', 'Prefers correspondence by email.');
INSERT INTO public.third_party_contact
    (third_party_contact_id, name_organisation, relationship, reference, address_line_1, postcode, country, version_number)
VALUES (930401, 'Harriet Evans', 'Solicitor', 'HE/DT/2026/014', '18 Market Street', 'B3 2LF', 930021, 2);
INSERT INTO public.parties
    (party_id, organisation, title, forenames, surname, birth_date, national_insurance_number,
     address_line_1, address_line_2, address_line_3, postcode, country_id, email_1,
     main_telephone_number, restrict_personal_information, account_type, last_changed_date)
VALUES
    (930011, false, 'Mr', 'Daniel James', 'Turner', DATE '1986-04-17', 'AB123456C',
     '34 Willow Road', 'Edgbaston', 'Birmingham', 'B15 2QP', 930021, 'daniel.turner@example.com',
     '07700 900123', false, 'Respondent', TIMESTAMP '2026-11-01 09:00:00'),
    (930012, false, 'Ms', 'Rebecca Louise', 'Bennett', DATE '1989-08-21', NULL,
     '12 Orchard Close', NULL, 'Worcester', 'WR1 2AB', 930021, 'rebecca.bennett@example.com',
     '07700 900456', false, 'Respondent', TIMESTAMP '2026-11-01 09:00:00');
INSERT INTO public.respondent_accounts
    (respondent_account_id, business_unit_id, debtor_detail_id, third_party_contact_id, account_number, application_id,
     account_balance, orders_balance, orders_amount, payment_period, total_arrears, account_status,
     last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
     credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement, version_number)
VALUES
    (930001, 31003, 930301, 930401, 'TEST-P11786-1', 31003, 123.45, 0, 0, 'Monthly', 0, 'L',
     TIMESTAMP '2026-11-01 09:00:00', TIMESTAMP '2026-11-01 09:00:00', false, 0, 0,
     'REMO In', false, 'None', 'Court', 7),
    (930002, 31003, NULL, NULL, 'TEST-P11786-2', 31003, 45.67, 0, 0, 'Monthly', 0, 'L',
     TIMESTAMP '2026-11-01 09:00:00', TIMESTAMP '2026-11-01 09:00:00', false, 0, 0,
     'REMO In', false, 'None', 'Court', 1);
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (930101, 930001, 930011, 'Respondent'), (930102, 930002, 930012, 'Respondent');
INSERT INTO public.aliases (alias_id, party_id, sequence_number, forenames, surname)
VALUES (930501, 930011, 1, 'Daniel James', 'Taylor');

SELECT plan(51);

-- -----------------------------------------------------------------------------
-- Scenario: Several saved business items create independent, immutable amendments.
-- Setup: Capture an account, then change personal, Country, alias and employer data.
-- Expected: Exact field codes/old/new values, actor/BU/function and snapshot cleanup.
-- -----------------------------------------------------------------------------
SELECT ok(to_regprocedure(
    'public.p_audit_finalise(bigint,public.t_associated_record_type_enum,smallint,character varying,character varying)')
    IS NOT NULL, 'finalise provider exists');
SELECT to_regprocedure(
    'public.p_audit_finalise(bigint,public.t_associated_record_type_enum,smallint,character varying,character varying)')
    IS NOT NULL AS provider_available \gset
\if :provider_available
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.parties SET surname = 'Morgan', birth_date = DATE '1986-05-18', country_id = 930022,
    other_telephone_number = '01632 960043' WHERE party_id = 930011;
UPDATE public.aliases SET surname = 'Reed' WHERE alias_id = 930501;
UPDATE public.debtor_detail SET employer_name = 'Westbrook Manufacturing Ltd' WHERE debtor_detail_id = 930301;
SELECT lives_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint,
    'caseworker-786', 'ACCOUNT_DETAILS')$$, 'finalise changed account');
SELECT is((SELECT count(*)::integer FROM public.amendments), 6, 'six business items');
SELECT is((SELECT string_agg(field_code::text, ',' ORDER BY field_code) FROM public.amendments),
    '1,2,11,15,16,21', 'exact changed field codes');
SELECT is((SELECT old_value FROM public.amendments WHERE field_code = 1), 'Mr Daniel James Turner',
    'combined old name');
SELECT is((SELECT new_value FROM public.amendments WHERE field_code = 1), 'Mr Daniel James Morgan',
    'combined saved name');
SELECT is((SELECT old_value FROM public.amendments WHERE field_code = 11), 'United Kingdom', 'old Country name');
SELECT is((SELECT new_value FROM public.amendments WHERE field_code = 11), 'France', 'new Country name');
SELECT is((SELECT new_value FROM public.amendments WHERE field_code = 16), 'Daniel James Reed',
    'combined alias name at stable position');
SELECT ok((SELECT bool_and(amended_by = 'caseworker-786') FROM public.amendments), 'BU actor retained');
SELECT ok((SELECT bool_and(function_code = 'ACCOUNT_DETAILS') FROM public.amendments), 'function retained');
SELECT ok((SELECT bool_and(associated_record_id = '930001' AND business_unit_id = 31003
    AND associated_record_type = 'respondent_accounts') FROM public.amendments), 'account and BU retained');
SELECT ok(to_regclass('pg_temp.temp_respondent_account_amendment_list') IS NULL, 'success drops snapshot');

-- -----------------------------------------------------------------------------
-- Scenario: Equivalent and excluded changes do not create business history.
-- Setup: Null becomes empty email; change only other information/restriction reason.
-- Expected: No extra business amendments.
-- -----------------------------------------------------------------------------
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.parties SET email_2 = '', restriction_reason = 'Safeguarding review retained.' WHERE party_id = 930011;
UPDATE public.debtor_detail SET other_personal_information = 'Please write by email.' WHERE debtor_detail_id = 930301;
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-786', 'ACCOUNT_DETAILS');
SELECT is((SELECT count(*)::integer FROM public.amendments), 6, 'equivalent/excluded changes have no history');

-- -----------------------------------------------------------------------------
-- Scenario: Missing and ambiguous catalogue mappings fail without partial history.
-- Setup: Remove an unreferenced field mapping; then duplicate its label under a valid distinct key.
-- Expected: Both failures propagate and finalise inserts no partial amendment rows.
-- -----------------------------------------------------------------------------
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.parties SET surname = 'Hayes', email_1 = 'daniel.morgan@example.com' WHERE party_id = 930011;
DELETE FROM public.amendment_fields WHERE field_code = 12;
SELECT throws_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint,
    'caseworker-786', 'ACCOUNT_DETAILS')$$, 'P0001', NULL, 'missing mapping fails');
SELECT is((SELECT count(*)::integer FROM public.amendments), 6, 'missing mapping does not insert partial history');
INSERT INTO public.amendment_fields VALUES (12, 'Main email address'), (30000, 'Main email address');
SELECT throws_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint,
    'caseworker-786', 'ACCOUNT_DETAILS')$$, 'P0001', NULL, 'ambiguous mapping fails');
DELETE FROM public.amendment_fields WHERE field_code = 30000;
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-786', 'ACCOUNT_DETAILS');
SELECT throws_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint,
    'caseworker-786', 'ACCOUNT_DETAILS')$$, 'P0001', NULL, 'missing snapshot fails');

-- -----------------------------------------------------------------------------
-- Scenario: Caller rollback and account/actor checks protect the audit unit.
-- Setup: Finalise within a savepoint; then use another account snapshot and invalid metadata.
-- Expected: Caller can roll back amendments; mismatches and missing metadata are rejected.
-- -----------------------------------------------------------------------------
SAVEPOINT before_change;
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.parties SET surname = 'Temporary' WHERE party_id = 930011;
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-786', 'ACCOUNT_DETAILS');
ROLLBACK TO SAVEPOINT before_change;
SELECT is((SELECT count(*)::integer FROM public.amendments), 8, 'caller rollback restores amendment history');
CALL public.p_audit_initialise(930002, 'respondent_accounts');
SELECT throws_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint,
    'caseworker-786', 'ACCOUNT_DETAILS')$$, 'P0001', NULL, 'mismatched snapshot fails');
CALL public.p_audit_initialise(930001, 'respondent_accounts');
SELECT throws_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31004::smallint,
    'caseworker-786', 'ACCOUNT_DETAILS')$$, 'P0001', NULL, 'wrong stored BU fails');
SELECT throws_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint,
    NULL, 'ACCOUNT_DETAILS')$$, 'P0001', NULL, 'missing actor fails');
SELECT throws_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint,
    'caseworker-786', 'UNSUPPORTED')$$, 'P0001', NULL, 'unsupported function fails');
SELECT lives_ok($$CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint,
    'caseworker-786', 'ACCOUNT_DETAILS')$$, 'a reused session can finalise the current snapshot');

-- -----------------------------------------------------------------------------
-- Scenario: Optional form whitespace is absent; populated spelling is preserved.
-- Setup: Clear whitespace while changing surname; then add/change populated text.
-- Expected: No whitespace-only amendment; null old value and exact populated text.
-- -----------------------------------------------------------------------------
SAVEPOINT before_whitespace;
UPDATE public.parties SET address_line_4 = E' \t ' WHERE party_id = 930011;
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.parties SET surname = 'Wilson', address_line_4 = NULL WHERE party_id = 930011;
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-786', 'ACCOUNT_DETAILS');
SELECT is((SELECT count(*)::integer FROM public.amendments), 9, 'only surname adds a business amendment');
SELECT is((SELECT count(*)::integer FROM public.amendments WHERE field_code = 8), 0,
    'clearing optional whitespace creates no address amendment');
ROLLBACK TO SAVEPOINT before_whitespace;
UPDATE public.parties SET address_line_4 = E' \t ' WHERE party_id = 930011;
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.parties SET address_line_4 = ' Apartment 3 ' WHERE party_id = 930011;
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-786', 'ACCOUNT_DETAILS');
SELECT is((SELECT old_value FROM public.amendments WHERE field_code = 8), NULL::text,
    'a populated addition records absent prior whitespace as null');
SELECT is((SELECT new_value FROM public.amendments WHERE field_code = 8), ' Apartment 3 ',
    'populated display text retains its exact spacing');
ROLLBACK TO SAVEPOINT before_whitespace;
UPDATE public.parties SET address_line_4 = ' Apartment 3 ' WHERE party_id = 930011;
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.parties SET address_line_4 = 'Apartment 3' WHERE party_id = 930011;
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-786', 'ACCOUNT_DETAILS');
SELECT results_eq($$SELECT old_value,new_value FROM public.amendments WHERE field_code=8$$,
    $$VALUES (' Apartment 3 '::text,'Apartment 3'::text)$$, 'populated spacing changes remain observable');
ROLLBACK TO SAVEPOINT before_whitespace;

-- -----------------------------------------------------------------------------
-- Scenario: Case-information groups create the five independently formatted items.
-- Setup: Change case type, full-length comment, both references and Authority choice.
-- Expected: Codes 54-58, complete comment/name history and no Party timestamp effect.
-- -----------------------------------------------------------------------------
SAVEPOINT case_information;
INSERT INTO public.major_creditors
    (major_creditor_id,business_unit_id,major_creditor_code,name,address_line_1,active,central_authority)
VALUES (931201,31003,'A801','Paris Central Authority','14 Rue des Tilleuls',true,true);
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.respondent_accounts SET casefile_type='REMO Out', account_comment=repeat('C',1000),
    remo_reference='FR/2026/00482', ca_reference='CA/2026/01842' WHERE respondent_account_id=930001;
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
VALUES (931101,930001,931201,'Central Authority');
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-801', 'ACCOUNT_DETAILS');
SELECT results_eq($$SELECT field_code::integer FROM public.amendments WHERE field_code>=54 ORDER BY field_code$$,
    $$VALUES (54),(55),(56),(57),(58)$$, 'each case-information business item is independently recorded');
SELECT is((SELECT new_value FROM public.amendments WHERE field_code=55),repeat('C',1000),
    'full comment is retained without truncation');
SELECT results_eq($$SELECT old_value,new_value FROM public.amendments WHERE field_code=58$$,
    $$VALUES (NULL::text,'Paris Central Authority'::text)$$, 'selection compares identity and records current name');
SELECT ok((SELECT bool_and(amended_by='caseworker-801' AND business_unit_id=31003
    AND function_code='ACCOUNT_DETAILS' AND associated_record_id='930001')
    FROM public.amendments WHERE field_code>=54), 'case-information metadata uses authenticated actor and stored ownership');
SELECT is((SELECT last_changed_date FROM public.parties WHERE party_id=930011),
    TIMESTAMP '2026-11-01 09:00:00', 'case information does not change the Party timestamp');

-- -----------------------------------------------------------------------------
-- Scenario: Deliberate clearing removes values without deleting the Authority master.
-- Setup: Capture the saved group, remove the relationship and optional text values.
-- Expected: Four independent removals, full old comment and an intact master row.
-- -----------------------------------------------------------------------------
DELETE FROM public.amendments WHERE field_code>=54;
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.respondent_accounts SET account_comment=NULL,remo_reference=NULL,ca_reference=NULL
    WHERE respondent_account_id=930001;
DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id=931101;
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-801', 'ACCOUNT_DETAILS');
SELECT results_eq($$SELECT field_code::integer FROM public.amendments WHERE field_code>=54 ORDER BY field_code$$,
    $$VALUES (55),(56),(57),(58)$$, 'clearing optional items creates separate removals');
SELECT ok((SELECT bool_and(new_value IS NULL) FROM public.amendments WHERE field_code>=54)
    AND (SELECT old_value=repeat('C',1000) FROM public.amendments WHERE field_code=55)
    AND EXISTS(SELECT 1 FROM public.major_creditors WHERE major_creditor_id=931201),
    'clearing keeps full old text and does not delete master data');
CALL public.p_audit_initialise(930001, 'respondent_accounts');
UPDATE public.respondent_accounts SET account_comment='',remo_reference='',ca_reference=''
    WHERE respondent_account_id=930001;
CALL public.p_audit_finalise(930001, 'respondent_accounts', 31003::smallint, 'caseworker-801', 'ACCOUNT_DETAILS');
SELECT is((SELECT count(*)::integer FROM public.amendments WHERE field_code>=54),4,
    'equivalent NULL and legacy empty optional text produce no further history');
ROLLBACK TO SAVEPOINT case_information;

-- -----------------------------------------------------------------------------
-- Scenario: Minor Creditor banking changes create separate account-owned amendments.
-- Setup: An individual creditor changes from no banking to UK, then non-UK banking.
-- Expected: No-change is empty; bank type and each bank field have distinct codes.
-- -----------------------------------------------------------------------------
INSERT INTO public.parties
    (party_id,organisation,title,forenames,surname,address_line_1,country_id,restrict_personal_information,account_type)
VALUES (957101,false,'Ms','Sarah Louise','Bennett','24 Willow Road',930021,false,'Minor Creditor');
INSERT INTO public.creditor_accounts
    (creditor_account_id,business_unit_id,account_number,creditor_account_type,minor_creditor_party_id,
     from_suspense,hold_payout,pay_by_bacs,version_number)
VALUES (957001,31003,'TEST-P11792-1','MN',957101,false,false,false,7);
CALL public.p_audit_initialise(957001,'creditor_accounts');
CALL public.p_audit_finalise(957001,'creditor_accounts',31003::smallint,'caseworker-792','ACCOUNT_DETAILS');
SELECT is((SELECT count(*) FROM public.amendments WHERE associated_record_type='creditor_accounts'),0::bigint,
    'unchanged creditor data creates no amendments');
CALL public.p_audit_initialise(957001,'creditor_accounts');
UPDATE public.creditor_accounts SET bank_account_name='Sarah Bennett',bank_sort_code='112233',
    bank_account_number='12345678',bank_account_reference='MAINTENANCE',pay_by_bacs=true
    WHERE creditor_account_id=957001;
CALL public.p_audit_finalise(957001,'creditor_accounts',31003::smallint,'caseworker-792','ACCOUNT_DETAILS');
SELECT results_eq($$SELECT field_code::integer FROM public.amendments
    WHERE associated_record_type='creditor_accounts' ORDER BY field_code$$,
    $$VALUES (42),(43),(44),(45),(46)$$,'UK bank type and four UK items are separately audited');
SELECT ok((SELECT bool_and(business_unit_id=31003 AND associated_record_id='957001'
    AND amended_by='caseworker-792' AND function_code='ACCOUNT_DETAILS'
    AND amended_date BETWEEN (CURRENT_TIMESTAMP AT TIME ZONE 'UTC') AND (clock_timestamp() AT TIME ZONE 'UTC'))
    FROM public.amendments WHERE associated_record_type='creditor_accounts'),
    'creditor audit records stored ownership, authenticated actor, function and server UTC time');
SELECT ok(to_regclass('pg_temp.temp_creditor_account_amendment_list') IS NULL,
    'successful creditor finalisation drops its snapshot');
CALL public.p_audit_initialise(957001,'creditor_accounts');
UPDATE public.creditor_accounts SET pay_by_bacs=false WHERE creditor_account_id=957001;
UPDATE public.parties SET organisation=NULL WHERE party_id=957101;
CALL public.p_audit_finalise(957001,'creditor_accounts',31003::smallint,'caseworker-792','ACCOUNT_DETAILS');
SELECT is((SELECT count(*) FROM public.amendments WHERE associated_record_type='creditor_accounts'),5::bigint,
    'payment method and equivalent organisation indicator changes add no history');
DELETE FROM public.amendments WHERE associated_record_type='creditor_accounts';
CALL public.p_audit_initialise(957001,'creditor_accounts');
UPDATE public.creditor_accounts SET bank_account_name=NULL,bank_sort_code=NULL,bank_account_number=NULL,
    bank_account_reference=NULL,non_uk_bank_detail='{"account_name":"Sarah Bennett","bic_or_swift_code":"ABCDEFGH",'
    '"iban":"FR761234567890","payment_reference":"SUPPORT","bank_name":"Banque Exemple",'
    '"branch_code_or_sort_code":"1234","account_number":"123456789012"}' WHERE creditor_account_id=957001;
CALL public.p_audit_finalise(957001,'creditor_accounts',31003::smallint,'caseworker-792','ACCOUNT_DETAILS');
SELECT results_eq($$SELECT field_code::integer FROM public.amendments
    WHERE associated_record_type='creditor_accounts' ORDER BY field_code$$,
    $$VALUES (42),(43),(44),(45),(46),(47),(48),(49),(50),(51),(52),(53)$$,
    'a branch transition records UK removals and each non-UK property separately');
SELECT results_eq($$SELECT old_value,new_value FROM public.amendments WHERE associated_record_type='creditor_accounts'
    AND field_code=49$$,$$VALUES (NULL::text,'FR761234567890'::text)$$,'IBAN is one addition, not a whole JSON value');

-- -----------------------------------------------------------------------------
-- Scenario: Missing mapping fails atomically while the caller owns rollback.
-- Setup: Capture, remove a required catalogue mapping and change the account number.
-- Expected: Original SQLSTATE, no partial amendments and the before-image retained.
-- -----------------------------------------------------------------------------
SAVEPOINT creditor_mapping_failure;
CALL public.p_audit_initialise(957001,'creditor_accounts');
UPDATE public.amendment_fields SET data_item='Unmapped synthetic item' WHERE field_code=53;
UPDATE public.creditor_accounts SET non_uk_bank_detail=jsonb_set(non_uk_bank_detail::jsonb,'{account_number}',
    '"234567890123"'::jsonb)::json WHERE creditor_account_id=957001;
SELECT throws_ok($$CALL public.p_audit_finalise(957001,'creditor_accounts',31003::smallint,
    'caseworker-792','ACCOUNT_DETAILS')$$,'P0001',NULL,'unmapped creditor amendment fails');
SELECT is((SELECT count(*) FROM public.amendments WHERE associated_record_type='creditor_accounts'),12::bigint,
    'failed finalisation writes no partial amendment');
SELECT ok(to_regclass('pg_temp.temp_creditor_account_amendment_list') IS NOT NULL,
    'failed finalisation leaves its captured state for caller rollback');
ROLLBACK TO SAVEPOINT creditor_mapping_failure;
CALL public.p_audit_initialise(957001,'creditor_accounts');
UPDATE public.parties SET country_id=930022 WHERE party_id=957101;
CALL public.p_audit_finalise(957001,'creditor_accounts',31003::smallint,'caseworker-792','ACCOUNT_DETAILS');
SELECT results_eq($$SELECT old_value,new_value FROM public.amendments WHERE associated_record_type='creditor_accounts'
    AND field_code=11$$,$$VALUES ('United Kingdom'::text,'France'::text)$$,
    'country compares identifiers and records readable names');

-- -----------------------------------------------------------------------------
-- Scenario: None removes the complete previous non-UK branch.
-- Setup: Clear the stored non-UK object after capturing the account.
-- Expected: One bank-type change and seven null-valued property removals.
-- -----------------------------------------------------------------------------
DELETE FROM public.amendments WHERE associated_record_type='creditor_accounts';
CALL public.p_audit_initialise(957001,'creditor_accounts');
UPDATE public.creditor_accounts SET non_uk_bank_detail=NULL WHERE creditor_account_id=957001;
CALL public.p_audit_finalise(957001,'creditor_accounts',31003::smallint,'caseworker-792','ACCOUNT_DETAILS');
SELECT is((SELECT count(*) FROM public.amendments WHERE associated_record_type='creditor_accounts'),8::bigint,
    'None records bank type and seven property removals');
SELECT ok((SELECT bool_and(new_value IS NULL AND old_value IS NOT NULL) FROM public.amendments
    WHERE associated_record_type='creditor_accounts' AND field_code BETWEEN 47 AND 53),
    'each removed bank property retains its previous value and null new value');
SELECT throws_ok($$CALL public.p_audit_finalise(957001,'creditor_accounts',31002::smallint,
    'caseworker-792','ACCOUNT_DETAILS')$$,'P0001',NULL,'stored creditor Business Unit must match finalisation');
\else
SELECT * FROM skip('provider absent before implementation', 50);
\endif
SELECT * FROM finish();
ROLLBACK;
