INSERT INTO parties (party_id, organisation, surname, forenames, birth_date, address_line_1,
                     country_id, restrict_personal_information, restriction_reason)
VALUES (700001, false, 'Synthetic Applicant', 'Synthetic', DATE '1990-01-01', 'Synthetic address',
        5000000301, true, 'Synthetic restriction');
INSERT INTO third_party_contact (third_party_contact_id, name_organisation, relationship, address_line_1, country)
VALUES (700006, 'Synthetic contact', 'Representative', 'Synthetic correspondence', 5000000301);
INSERT INTO creditor_accounts (creditor_account_id, business_unit_id, account_number, creditor_account_type,
                               minor_creditor_party_id, from_suspense, hold_payout, pay_by_bacs,
                               bank_account_name, bank_sort_code, bank_account_number, bank_account_reference,
                               third_party_contact_id, version_number)
VALUES (700002, 1, 'A700002', 'MN', 700001, false, false, true,
        'Synthetic holder', '112233', '12345678', 'Synthetic ref', 700006, 7);
INSERT INTO respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (700003, 101, 700002, 'Applicant');
INSERT INTO aliases (alias_id, party_id, forenames, surname, sequence_number)
VALUES (700004, 700001, 'Synthetic second', 'Alias', 2), (700005, 700001, 'Synthetic first', 'Alias', 1);
