-- Synthetic data for the provisional Header contract and real Respondent association lookup.
-- Apply once after provisional-respondent-header.sql, on the disposable Account Details database only.
-- The Header view is a flat consumer fixture, not a reproduction of production joins.

INSERT INTO public.business_units (
    business_unit_id, business_unit_code, business_unit_name, business_unit_type, opal_domain, welsh_language
) VALUES (31001, 'SYN1', 'Synthetic Header BU', 'Accounting Division', 'MAINTENANCE', FALSE);

INSERT INTO public.maintenance_applications (
    application_id, application_code, application_title, application_group, active, date_used_from
) VALUES (31001, 'SYNHDR', 'Synthetic Header application', 'Synthetic', TRUE, DATE '2026-01-01');

INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
VALUES (900021, 31001, 'Synthetic Country', DATE '2026-01-01', TRUE);

INSERT INTO public.parties (
    party_id, organisation, forenames, surname, birth_date, address_line_1,
    restrict_personal_information, country_id, account_type
) VALUES (900011, FALSE, 'Synthetic', 'Respondent', DATE '1988-02-29', 'Synthetic address', FALSE, 900021, 'Respondent');

INSERT INTO public.respondent_accounts (
    respondent_account_id, business_unit_id, account_number, application_id,
    account_balance, orders_balance, orders_amount, payment_period, total_arrears, account_status,
    last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
    credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement, version_number
) VALUES (
    900001, 31001, 'SYNTHETIC-RESPONDENT', 31001,
    123.45, 0, 0, 'Monthly', 67.89, 'L',
    TIMESTAMP '2026-02-28 23:59:58', TIMESTAMP '2026-02-28 23:59:58', FALSE, 0,
    0, 'REMO In', FALSE, 'None', 'Court', 7
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id, respondent_account_id, associated_account_id, association_type
) VALUES (900101, 900001, 900011, 'Respondent');

INSERT INTO account_details_contract_fixture.respondent_header (
    respondent_account_id, business_unit_id, version_number, business_unit_code, business_unit_name,
    account_number, casefile_type, account_status, respondent_forenames, respondent_surname,
    account_balance, total_arrears, date_arrears_last_updated
) VALUES (
    900001, 31001, 7, 'SYN1', 'Synthetic Header BU',
    'SYNTHETIC-RESPONDENT', 'REMO In', 'L', 'Synthetic', 'Respondent',
    123.45, 67.89, TIMESTAMP '2026-02-28 23:59:58'
);
