INSERT INTO parties (party_id, organisation, surname, forenames, address_line_1, country_id,
                     restrict_personal_information)
VALUES (9000000004, false, 'Applicant', 'Synthetic', 'Synthetic address', 5000000301, false);
INSERT INTO creditor_accounts (creditor_account_id, business_unit_id, account_number, creditor_account_type,
                               minor_creditor_party_id, from_suspense, hold_payout, pay_by_bacs, version_number)
VALUES (9000000003, 1, 'SYNTH-APP', 'MN', 9000000004, false, false, true, 7);
INSERT INTO respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (9000000002, 101, 9000000003, 'Applicant');
INSERT INTO aliases (alias_id, party_id, surname, forenames, sequence_number)
VALUES (9000000005, 9000000004, 'Alias', 'Synthetic', 2);
