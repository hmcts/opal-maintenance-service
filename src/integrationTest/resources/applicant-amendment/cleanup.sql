DELETE FROM respondent_account_parties WHERE respondent_account_party_id = 9000000002;
DELETE FROM aliases WHERE party_id = 9000000004;
DELETE FROM creditor_accounts WHERE creditor_account_id = 9000000007;
WITH removed AS (
    DELETE FROM creditor_accounts WHERE creditor_account_id = 9000000003 RETURNING third_party_contact_id
)
DELETE FROM third_party_contact t USING removed r WHERE t.third_party_contact_id = r.third_party_contact_id
  AND NOT EXISTS (SELECT 1 FROM respondent_accounts ra WHERE ra.third_party_contact_id = t.third_party_contact_id);
DELETE FROM parties WHERE party_id = 9000000004;
DELETE FROM third_party_contact WHERE third_party_contact_id = 9000000006;
DELETE FROM respondent_accounts WHERE respondent_account_id = 101;
DELETE FROM results WHERE result_id = 'MAT';
DELETE FROM countries WHERE country_id = 5000000301;
DELETE FROM maintenance_applications WHERE application_id = 31020;
DELETE FROM business_units WHERE business_unit_id = 1;
DELETE FROM business_units WHERE business_unit_id = 2;
