-- PO-11777 synthetic consumer fixtures; schema and view remain owned by PO-11809.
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
