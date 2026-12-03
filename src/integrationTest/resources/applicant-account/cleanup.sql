DELETE FROM respondent_account_parties WHERE respondent_account_party_id IN (700003, 700007);
DELETE FROM respondent_accounts WHERE respondent_account_id = 700008;
DELETE FROM aliases WHERE party_id = 700001;
DELETE FROM creditor_accounts WHERE creditor_account_id = 700002;
DELETE FROM third_party_contact WHERE third_party_contact_id = 700006;
DELETE FROM parties WHERE party_id = 700001;
