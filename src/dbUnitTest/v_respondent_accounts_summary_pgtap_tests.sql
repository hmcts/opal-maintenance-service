/**
 * OPAL Program
 *
 * MODULE      : v_respondent_accounts_summary_pgtap_tests.sql
 * DESCRIPTION : Verify the Respondent At a Glance account and party projection.
 *
 * CHANGE HISTORY:
 * Date        Author            Ticket        Nature of Change
 * ----------  ----------------  ------------  ----------------------------------------
 * 17/12/2026  Kamil Abdulsalam  PO-11818      Add the owning pgTAP suite.
 */
-- OPAL-DB-UPGRADE {"id":"respondent_accounts_summary.create","candidate":"ddl/V1_90__create_v_respondent_accounts_summary.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_respondent_accounts_summary"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"respondent_accounts_summary.current"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;

SELECT plan(12);
SELECT has_view('public', 'v_respondent_accounts_summary', 'At a Glance view exists');

-- Check native source types, including the Applicant role and full arrears timestamp.
SELECT is((
    SELECT array_agg(attname || ' ' || format_type(atttypid, atttypmod) ORDER BY attnum)
    FROM pg_attribute
    WHERE attrelid = 'public.v_respondent_accounts_summary'::regclass AND attnum > 0 AND NOT attisdropped
), ARRAY[
    'respondent_account_id bigint',
    'version_number bigint',
    'remo_reference character varying(20)',
    'ca_reference character varying(50)',
    'account_comment text',
    'date_arrears_last_updated timestamp without time zone',
    'respondent_party_id bigint',
    'respondent_title character varying(20)',
    'respondent_forenames character varying(50)',
    'respondent_surname character varying(50)',
    'respondent_birth_date date',
    'respondent_restrict_personal_information boolean',
    'respondent_address_line_1 character varying(35)',
    'respondent_address_line_2 character varying(35)',
    'respondent_address_line_3 character varying(35)',
    'respondent_address_line_4 character varying(35)',
    'respondent_address_line_5 character varying(35)',
    'respondent_postcode character varying(10)',
    'respondent_country_id bigint',
    'respondent_email_1 character varying(80)',
    'applicant_account_id bigint',
    'applicant_account_number character varying(20)',
    'applicant_party_id bigint',
    'applicant_party_type t_association_type_enum',
    'applicant_organisation boolean',
    'applicant_title character varying(20)',
    'applicant_forenames character varying(50)',
    'applicant_surname character varying(50)',
    'applicant_restrict_personal_information boolean',
    'applicant_organisation_name character varying(80)',
    'central_authority_id bigint',
    'central_authority_name character varying(100)'
], 'summary columns preserve the ordered account and party contract');

SELECT ok(obj_description('public.v_respondent_accounts_summary'::regclass, 'pg_class') <> '',
          'At a Glance view is documented');

-- One published Respondent and Applicant per account. Reuse numbers across
-- different ID domains to make a party/account join on the wrong key observable.
INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language)
VALUES (31818, 'Q818', 'Synthetic test area', 'Area', false);
INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
VALUES (-1181800, 31818, 'Synthetic test country', DATE '2000-01-01', true);
INSERT INTO public.maintenance_applications
    (application_id, application_code, application_title, application_group, active, date_used_from)
VALUES (-31818, 'Q818', 'Synthetic application', 'Synthetic', true, DATE '2000-01-01');

INSERT INTO public.respondent_accounts
    (respondent_account_id, business_unit_id, account_number, application_id,
     account_balance, orders_balance, orders_amount, payment_period, total_arrears, account_status,
     last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
     credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement,
     remo_reference, ca_reference, account_comment, version_number)
VALUES
    (-1181801, 31818, 'Q818-R1', -31818, 10, 0, 0, 'Monthly', 0, 'L', '2026-10-01',
     '2026-10-01 17:23:45', false, 0, 0, 'REMO In', false, 'None', 'Court', 'REMO-A', 'CA-A', 'Comment A', 3),
    (-1181802, 31818, 'Q818-R2', -31818, 85, 0, 0, 'Monthly', 0, 'L', '2026-11-02',
     '2026-11-02 08:09:10', false, 0, 0, 'REMO In', false, 'None', 'Court', 'REMO-B', NULL, 'Comment B', 9);

INSERT INTO public.parties
    (party_id, account_type, organisation, organisation_name, title, forenames, surname, birth_date,
     address_line_1, address_line_2, address_line_3, address_line_4, address_line_5, postcode,
     country_id, email_1, email_2, restrict_personal_information)
VALUES
    (-1181811, 'Respondent', false, NULL, 'Ms', 'First', 'Respondent', '1980-02-03',
     'Line A', 'Line B', 'Line C', 'Line D', 'Line E', 'AA1 1AA', -1181800,
     'primary@example.invalid', 'secondary@example.invalid', true),
    (-1181812, 'Respondent', false, NULL, NULL, 'Second', 'Respondent', NULL,
     'Street B', NULL, NULL, NULL, NULL, NULL, -1181800, NULL, 'other@example.invalid', false),
    (-1181821, 'Minor Creditor', false, NULL, 'Dr', 'First', 'Applicant', NULL,
     'Street C', NULL, NULL, NULL, NULL, NULL, -1181800, NULL, NULL, true),
    (-1181822, 'Minor Creditor', true, 'Synthetic organisation', NULL, NULL, NULL, NULL,
     'Street D', NULL, NULL, NULL, NULL, NULL, -1181800, NULL, NULL, false);

INSERT INTO public.creditor_accounts
    (creditor_account_id, business_unit_id, account_number, creditor_account_type,
     minor_creditor_party_id, from_suspense, hold_payout, pay_by_bacs)
VALUES
    (-1181812, 31818, 'Q818-A1', 'MN', -1181821, false, false, false),
    (-1181811, 31818, 'Q818-A2', 'MN', -1181822, false, false, false);
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, association_type, associated_account_id)
VALUES
    (-1181831, -1181801, 'Respondent', -1181811),
    (-1181832, -1181801, 'Applicant', -1181812),
    (-1181833, -1181802, 'Respondent', -1181812),
    (-1181834, -1181802, 'Applicant', -1181811);

-- Compare complete expected rows for the chosen account, including duplicate counts.
SELECT results_eq(
    $$SELECT version_number, remo_reference::text, ca_reference::text, account_comment, date_arrears_last_updated
        FROM public.v_respondent_accounts_summary WHERE respondent_account_id = -1181801$$,
    $$VALUES (3::bigint, 'REMO-A'::text, 'CA-A'::text, 'Comment A'::text, TIMESTAMP '2026-10-01 17:23:45')$$,
    'first account returns its references, version, comment and stored arrears timestamp');
SELECT results_eq(
    $$SELECT version_number, remo_reference::text, ca_reference::text, account_comment, date_arrears_last_updated
        FROM public.v_respondent_accounts_summary WHERE respondent_account_id = -1181802$$,
    $$VALUES (9::bigint, 'REMO-B'::text, NULL::text, 'Comment B'::text, TIMESTAMP '2026-11-02 08:09:10')$$,
    'second account returns its own values and survives its missing optional case reference');

SELECT results_eq(
    $$SELECT respondent_party_id, respondent_title::text, respondent_forenames::text, respondent_surname::text,
             respondent_birth_date, respondent_restrict_personal_information, respondent_address_line_1::text,
             respondent_address_line_2::text, respondent_address_line_3::text, respondent_address_line_4::text,
             respondent_address_line_5::text, respondent_postcode::text, respondent_country_id, respondent_email_1::text
        FROM public.v_respondent_accounts_summary WHERE respondent_account_id = -1181801$$,
    $$VALUES (-1181811::bigint, 'Ms'::text, 'First'::text, 'Respondent'::text, DATE '1980-02-03', true,
              'Line A'::text, 'Line B'::text, 'Line C'::text, 'Line D'::text, 'Line E'::text, 'AA1 1AA'::text,
              -1181800::bigint, 'primary@example.invalid'::text)$$,
    'Respondent identity, address and primary contact come from the typed Respondent link');

SELECT results_eq(
    $$SELECT applicant_account_id, applicant_account_number::text, applicant_party_id, applicant_party_type::text,
             applicant_organisation, applicant_title::text, applicant_forenames::text, applicant_surname::text,
             applicant_restrict_personal_information, applicant_organisation_name::text
        FROM public.v_respondent_accounts_summary WHERE respondent_account_id IN (-1181801, -1181802)
       ORDER BY respondent_account_id DESC$$,
    $$VALUES (-1181812::bigint, 'Q818-A1'::text, -1181821::bigint, 'Applicant'::text, false, 'Dr'::text,
              'First'::text, 'Applicant'::text, true, NULL::text),
             (-1181811::bigint, 'Q818-A2'::text, -1181822::bigint, 'Applicant'::text, true, NULL::text,
              NULL::text, NULL::text, false, 'Synthetic organisation'::text)$$,
    'each Applicant resolves through its creditor account to the individual or organisation party');

-- Two case-linked authorities, including one closed to new selection.
-- A third is an order creditor only. Its creditor account ID deliberately
-- equals the first authority's Major Creditor ID.
INSERT INTO public.major_creditors
    (major_creditor_id, business_unit_id, major_creditor_code, name, address_line_1, active, central_authority)
VALUES
    (-1181851, 31818, 'QCA1', 'Case authority one', 'Street E', true, true),
    (-1181852, 31818, 'QCA2', 'Case authority two', 'Street F', false, true),
    (-1181853, 31818, 'QORD', 'Order creditor only', 'Street G', true, true),
    (-1181854, 31818, 'QOLD', 'Former authority', 'Street H', true, true);
INSERT INTO public.creditor_accounts
    (creditor_account_id, business_unit_id, account_number, creditor_account_type,
     major_creditor_id, from_suspense, hold_payout, pay_by_bacs)
VALUES (-1181851, 31818, 'Q818-MJ', 'MJ', -1181853, false, false, false);
INSERT INTO public.results
    (result_id, result_title, order_term, enforcement_result, case_result, active, order_accruing,
     requires_creditor, enforcement_hold, requires_enforcer, generates_hearing, generates_warrant,
     lists_monies, requires_employment_data, allow_additional_action, enf_next_permitted_actions,
     manual_enforcement, auto_enforcement)
VALUES ('Q818OT', 'Synthetic order', true, false, false, true, false, true, false, false,
        false, false, false, false, false, '', false, false);
INSERT INTO public.order_terms
    (order_terms_id, respondent_account_id, creditor_account_id, result_id, posted_date,
     imposed_date, imposed_amount, completed)
VALUES (-1181861, -1181801, -1181851, 'Q818OT', '2026-10-01', '2026-10-01', 10, false);
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, association_type, associated_account_id)
VALUES
    (-1181835, -1181801, 'Central Authority', -1181851),
    (-1181836, -1181801, 'Central Authority', -1181852),
    (-1181837, -1181801, 'Central Authority', -1181854);
UPDATE public.major_creditors SET central_authority = false WHERE major_creditor_id = -1181854;

SELECT bag_eq(
    $$SELECT central_authority_id, central_authority_name::text, account_comment, date_arrears_last_updated
        FROM public.v_respondent_accounts_summary WHERE respondent_account_id = -1181801$$,
    $$VALUES (-1181851::bigint, 'Case authority one'::text, 'Comment A'::text, TIMESTAMP '2026-10-01 17:23:45'),
             (-1181852::bigint, 'Case authority two'::text, 'Comment A'::text, TIMESTAMP '2026-10-01 17:23:45')$$,
    'each qualifying case link returns its authority and the account values, irrespective of order creditors');
SELECT results_eq(
    $$SELECT central_authority_id, central_authority_name::text, account_comment, date_arrears_last_updated
        FROM public.v_respondent_accounts_summary WHERE respondent_account_id = -1181802$$,
    $$VALUES (NULL::bigint, NULL::text, 'Comment B'::text, TIMESTAMP '2026-11-02 08:09:10')$$,
    'an account without an authority link returns once with null authority fields and its own values');

CREATE TEMP TABLE summary_before_notes ON COMMIT DROP AS
    SELECT * FROM public.v_respondent_accounts_summary WHERE respondent_account_id = -1181801;
INSERT INTO public.notes
    (note_id, note_type, associated_record_type, associated_record_id, note_text, posted_date)
VALUES
    (-1181841, 'NT', 'respondent_accounts', '-1181801', 'Synthetic note 1', '2026-10-02'),
    (-1181842, 'NT', 'respondent_accounts', '-1181801', 'Synthetic note 2', '2026-10-03');
SELECT bag_eq(
    $$SELECT * FROM public.v_respondent_accounts_summary WHERE respondent_account_id = -1181801$$,
    $$SELECT * FROM summary_before_notes$$,
    'adding two notes preserves the complete summary row set and its multiplicity');

UPDATE public.respondent_accounts SET account_comment = NULL WHERE respondent_account_id = -1181802;
SELECT results_eq(
    $$SELECT account_comment, respondent_email_1::text FROM public.v_respondent_accounts_summary
       WHERE respondent_account_id = -1181802$$,
    $$VALUES (NULL::text, NULL::text)$$,
    'absent comment and primary email preserve the account with null values');
SELECT is_empty(
    $$SELECT * FROM public.v_respondent_accounts_summary WHERE respondent_account_id = -1181899$$,
    'an unknown Respondent account has no summary');

SELECT * FROM finish();
ROLLBACK;
