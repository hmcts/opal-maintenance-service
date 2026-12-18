-- PO-11778 synthetic header consumer data; the view remains owned by PO-11806.
INSERT INTO parties (party_id, organisation, forenames, surname, birth_date, restrict_personal_information,
                     address_line_1, country_id)
VALUES (9000000004, NULL, 'Synthetic', 'Applicant', DATE '2000-01-01', true,
        'Synthetic applicant address', 5000000301),
       (9000000005, false, 'Synthetic', 'Respondent', DATE '1990-01-01', false,
        'Synthetic respondent address', 5000000301),
       (9000000006, false, 'Synthetic', 'Other respondent', NULL, false,
        'Synthetic other address', 5000000301);

INSERT INTO creditor_accounts (creditor_account_id, business_unit_id, account_number, creditor_account_type,
    minor_creditor_party_id, from_suspense, hold_payout, pay_by_bacs, version_number)
VALUES (9000000003, 1, 'SYNTH-A', 'MN', 9000000004, false, true, true, 7),
       (9000000007, 1, 'SYNTH-OTHER', 'MN', 9000000004, false, false, false, 1);

INSERT INTO respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (9000000001, 101, 9000000005, 'Respondent'),
       (9000000002, 101, 9000000003, 'Applicant');

-- A second case allows ambiguity to be tested without violating the per-Respondent Applicant index.
INSERT INTO respondent_accounts
    (respondent_account_id, business_unit_id, account_number, application_id, account_balance,
     orders_balance, orders_amount, payment_period, total_arrears, account_status,
     last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
     credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement,
     version_number)
SELECT 102, business_unit_id, 'SYNTH-R2', application_id, account_balance, orders_balance, orders_amount,
     payment_period, total_arrears, account_status, last_movement_date, date_arrears_last_updated,
     allow_cheques, cheque_clearance_period, credit_trans_clearance_period, casefile_type,
     interest_flag, indexation, payment_arrangement, version_number
  FROM respondent_accounts WHERE respondent_account_id = 101;
