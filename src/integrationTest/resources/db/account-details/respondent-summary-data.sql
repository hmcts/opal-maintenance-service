-- Each row describes a separate published case. The last two exercise BIGINT across the HTTP boundary.
CREATE TEMP TABLE summary_cases ON COMMIT DROP AS
SELECT * FROM (VALUES
    (900001::bigint, 900011::bigint, 900031::bigint, 900041::bigint, 900051::bigint, 900021::bigint,
        900071::bigint, 901101::bigint, 901201::bigint),
    (9007199254740993, 900012, 9007199254740993, 9007199254740993, 9007199254740993, 9007199254740993,
        9007199254740993, 901102, 901202),
    (9223372036854775807, 900013, 9223372036854775807, 9223372036854775807, 9223372036854775807, 9223372036854775807,
        9223372036854775807, 901103, 901203)
) AS cases(account_id, respondent_id, applicant_link_id, creditor_id, applicant_id, country_id,
           authority_id, respondent_link_id, authority_link_id);

-- Reset just these cases between requests. Each HTTP request commits its own transaction for audit verification.
DELETE FROM public.respondent_account_parties WHERE respondent_account_id IN (SELECT account_id FROM summary_cases);
DELETE FROM public.respondent_accounts WHERE respondent_account_id IN (SELECT account_id FROM summary_cases);
DELETE FROM public.creditor_accounts WHERE creditor_account_id IN (SELECT creditor_id FROM summary_cases);
DELETE FROM public.parties WHERE party_id IN (SELECT respondent_id FROM summary_cases UNION SELECT applicant_id FROM summary_cases);
DELETE FROM public.major_creditors WHERE major_creditor_id IN (SELECT authority_id FROM summary_cases);
DELETE FROM public.countries WHERE country_id IN (SELECT country_id FROM summary_cases);

INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, welsh_language)
VALUES (31001, 'S776', 'Synthetic Respondent area', 'Area', false),
       (31002, 'A776', 'Synthetic Applicant area', 'Area', false) ON CONFLICT (business_unit_id) DO NOTHING;
INSERT INTO public.maintenance_applications
    (application_id, application_code, application_title, application_group, active, date_used_from)
VALUES (31001, 'S776', 'Synthetic application', 'Synthetic', true, DATE '2020-01-01')
ON CONFLICT (application_id) DO NOTHING;
INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
SELECT country_id, 31001, 'Synthetic Country', DATE '2000-01-01', true FROM summary_cases;

INSERT INTO public.parties
    (party_id, account_type, organisation, forenames, surname, birth_date, restrict_personal_information,
     address_line_1, address_line_2, address_line_3, address_line_4, address_line_5, country_id, email_1)
SELECT respondent_id, 'Respondent', false, 'Synthetic', 'Respondent',
       CASE WHEN account_id = 900001 THEN DATE '1988-02-29' END, false,
       'Synthetic address', 'Synthetic line 2', 'Synthetic line 3', 'Synthetic line 4', 'Synthetic line 5',
       country_id, 'respondent@example.invalid' FROM summary_cases;
INSERT INTO public.parties
    (party_id, account_type, organisation, forenames, surname, restrict_personal_information, address_line_1, country_id, email_1)
SELECT applicant_id, 'Minor Creditor', false, 'Synthetic', 'Applicant', false, 'Synthetic applicant address',
       country_id, 'applicant@example.invalid' FROM summary_cases;
INSERT INTO public.creditor_accounts
    (creditor_account_id, business_unit_id, account_number, creditor_account_type, minor_creditor_party_id,
     from_suspense, hold_payout, pay_by_bacs)
SELECT creditor_id, 31002, CASE WHEN account_id = 900001 THEN 'SYNTHETIC-APPLICANT' ELSE creditor_id::text END,
       'MN', applicant_id, false, false, false FROM summary_cases;
INSERT INTO public.respondent_accounts
    (respondent_account_id, business_unit_id, account_number, application_id, account_balance, orders_balance,
     orders_amount, payment_period, total_arrears, account_status, last_movement_date, date_arrears_last_updated,
     allow_cheques, cheque_clearance_period, credit_trans_clearance_period, casefile_type, interest_flag,
     indexation, payment_arrangement, remo_reference, ca_reference, account_comment, version_number)
SELECT account_id, 31001, account_id::text, 31001, 10, 0, 0, 'Monthly', 0, 'L', DATE '2026-01-01', DATE '2026-01-01',
       false, 0, 0, 'REMO In', false, 'None', 'Court', 'SYNTHETIC-REMO', 'SYNTHETIC-AUTHORITY',
       'Synthetic development comment', 7 FROM summary_cases;
INSERT INTO public.major_creditors
    (major_creditor_id, business_unit_id, major_creditor_code, name, address_line_1, active, central_authority)
SELECT authority_id, 31001, right(respondent_id::text, 4), 'Synthetic authority', 'Synthetic address', true, true
FROM summary_cases;
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
SELECT respondent_link_id, account_id, respondent_id, 'Respondent' FROM summary_cases;
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
SELECT applicant_link_id, account_id, creditor_id, 'Applicant' FROM summary_cases;
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
SELECT authority_link_id, account_id, authority_id, 'Central Authority' FROM summary_cases WHERE account_id <> 900001;
