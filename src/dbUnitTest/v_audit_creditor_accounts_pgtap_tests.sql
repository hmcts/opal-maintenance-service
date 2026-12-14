/**
 * OPAL Program
 *
 * MODULE      : v_audit_creditor_accounts_pgtap_tests.sql
 * DESCRIPTION : Verify the test-owned Minor Creditor audit projection, identity and banking scope.
 *
 * CHANGE HISTORY:
 * Date        Author    Ticket    Nature of Change
 * ----------  --------  --------  ----------------------------------------
 * 14/12/2026  tonymort  PO-11792  Initial pgTAP test suite.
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
SELECT plan(7);

-- -----------------------------------------------------------------------------
-- Scenario: Creditor audit values belong only to the selected account and Party.
-- Setup: Two distinct individuals, one UK account and one organisation/non-UK account.
-- Expected: One selected row, correct names and all separate stored banking fields.
-- -----------------------------------------------------------------------------
INSERT INTO public.countries (country_id,cjs_code,country_name,date_used_from,active)
VALUES (957021,31791,'United Kingdom',DATE '2000-01-01',true);
INSERT INTO public.business_units
    (business_unit_id,business_unit_code,business_unit_name,business_unit_type,opal_domain,welsh_language)
VALUES (31971,'P792','Worcester test unit','Accounting Division','MAINTENANCE',false);
INSERT INTO public.parties
    (party_id,organisation,organisation_name,title,forenames,surname,address_line_1,country_id,
     restrict_personal_information,account_type)
VALUES (957101,false,NULL,'Ms','Sarah Louise','Bennett','24 Willow Road',957021,false,'Minor Creditor'),
       (957102,true,'Willow Support Trust',NULL,NULL,NULL,'18 Market Street',957021,false,'Minor Creditor');
INSERT INTO public.creditor_accounts
    (creditor_account_id,business_unit_id,account_number,creditor_account_type,minor_creditor_party_id,
     from_suspense,hold_payout,pay_by_bacs,bank_account_name,bank_sort_code,bank_account_number,
     bank_account_reference,non_uk_bank_detail,version_number)
VALUES (957001,31971,'TEST-P11792-1','MN',957101,false,false,true,'Sarah Bennett','112233','12345678','MAINTENANCE',NULL,7),
       (957002,31971,'TEST-P11792-2','MN',957102,false,false,false,NULL,NULL,NULL,NULL,
        '{"account_name":"Willow Trust","bic_or_swift_code":"ABCDEFGH","iban":"FR761234567890",'
        '"payment_reference":"SUPPORT","bank_name":"Banque Exemple","branch_code_or_sort_code":"1234",'
        '"account_number":"123456789012"}',2);
SELECT is((SELECT count(*) FROM public.v_audit_creditor_accounts WHERE creditor_account_id=957001),
    1::bigint,'selected creditor returns one audit row');
SELECT results_eq($$SELECT party_party_id,party_forenames,party_surname FROM public.v_audit_creditor_accounts
    WHERE creditor_account_id=957001$$,$$VALUES (957101::bigint,'Sarah Louise'::varchar,'Bennett'::varchar)$$,
    'selected creditor retains its own Party identity and individual name');
SELECT results_eq($$SELECT bank_account_name,bank_sort_code,bank_account_number,bank_account_reference
    FROM public.v_audit_creditor_accounts WHERE creditor_account_id=957001$$,
    $$VALUES ('Sarah Bennett'::varchar,'112233'::varchar,'12345678'::varchar,'MAINTENANCE'::varchar)$$,
    'UK banking comes from the selected creditor account');
SELECT is((SELECT party_organisation_name::text FROM public.v_audit_creditor_accounts WHERE creditor_account_id=957002),
    'Willow Support Trust','organisation name is retained independently of UK banking');
SELECT is((SELECT non_uk_bank_detail::jsonb->>'iban' FROM public.v_audit_creditor_accounts WHERE creditor_account_id=957002),
    'FR761234567890','non-UK properties remain individually accessible');
SELECT results_eq($$SELECT bank_account_type FROM public.v_audit_creditor_accounts
    WHERE creditor_account_id IN (957001,957002) ORDER BY creditor_account_id$$,
    $$VALUES ('UK Bank'::text),('Non-UK Bank'::text)$$,'bank type is derived from saved banking');
UPDATE public.creditor_accounts SET bank_account_name=NULL,bank_sort_code=NULL,bank_account_number=NULL,
    bank_account_reference=NULL WHERE creditor_account_id=957001;
SELECT is((SELECT bank_account_type FROM public.v_audit_creditor_accounts WHERE creditor_account_id=957001),
    'None or not applicable','bank type does not use the independent pay-by-BACS flag');
SELECT * FROM finish();
ROLLBACK;
