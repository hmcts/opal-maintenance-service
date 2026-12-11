-- PO-11791 synthetic integration data over migrated tables; no provider/view or Flyway changes.
-- The Java fixture commits this script atomically and cleans up only after successful creation.
DO $fixture$
BEGIN
    IF EXISTS (SELECT 1 FROM public.business_units WHERE business_unit_id IN (31961, 31962))
        OR EXISTS (SELECT 1 FROM public.countries WHERE country_id IN (956901, 956902))
        OR EXISTS (SELECT 1 FROM public.maintenance_applications WHERE application_id = 31961)
        OR EXISTS (SELECT 1 FROM public.creditor_accounts
                    WHERE creditor_account_id BETWEEN 956001 AND 956010
                       OR creditor_account_id = 9007199254750993)
        OR EXISTS (SELECT 1 FROM public.parties
                    WHERE party_id BETWEEN 956011 AND 956020
                       OR party_id IN (956111, 9007199254750995))
        OR EXISTS (SELECT 1 FROM public.respondent_accounts WHERE respondent_account_id = 956101)
        OR EXISTS (SELECT 1 FROM public.respondent_account_parties
                    WHERE respondent_account_party_id IN (956201, 956202)) THEN
        RAISE EXCEPTION 'PO-11791 setup refused existing fixture identities';
    END IF;
END;
$fixture$;

INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, opal_domain, welsh_language)
VALUES
    (31961, 'MC91', 'Northshire Maintenance', 'Accounting Division', 'MAINTENANCE', FALSE),
    (31962, 'MC92', 'Westshire Maintenance', 'Accounting Division', 'MAINTENANCE', FALSE);

INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
VALUES
    (956901, 31961, 'United Kingdom', DATE '2026-01-01', TRUE),
    (956902, 31962, 'France', DATE '2026-01-01', TRUE);

INSERT INTO public.maintenance_applications
    (application_id, application_code, application_title, application_group, active, date_used_from)
VALUES (31961, 'MCDETL', 'Minor Creditor details verification', 'Maintenance', TRUE, DATE '2026-01-01');

INSERT INTO public.parties
    (party_id, organisation, title, forenames, surname, organisation_name, address_line_1,
     address_line_2, postcode, country_id, restrict_personal_information, restriction_reason,
     account_type, birth_date, email_1)
SELECT fixture.id, fixture.organisation, fixture.title, fixture.forenames, fixture.surname,
       fixture.organisation_name,
       CASE WHEN fixture.country_id = 956902 THEN '24 rue des Lilas' ELSE '12 Orchard Way' END,
       CASE WHEN fixture.country_id = 956902 THEN 'Lyon' ELSE 'Cambridge' END,
       CASE WHEN fixture.country_id = 956902 THEN '69003' ELSE 'CB2 1AB' END,
       fixture.country_id, TRUE, 'SYNTHETIC_EXCLUDED_REASON',
       fixture.account_type::public.t_party_account_type_enum, DATE '1985-04-17', 'synthetic@example.invalid'
  FROM (VALUES
      (956011::bigint, FALSE, 'Ms', 'Helen', 'Carter', NULL, 956901::bigint, 'Minor Creditor'),
      (956012, TRUE, NULL, NULL, NULL, 'Meridian Support Foundation', 956902, 'Minor Creditor'),
      (956013, FALSE, 'Ms', 'Rachel', 'Collins', NULL, 956902, 'Minor Creditor'),
      (956014, FALSE, 'Mr', 'Samuel', 'Bennett', NULL, 956901, 'Minor Creditor'),
      (956015, FALSE, 'Ms', 'Tara', 'Evans', NULL, 956901, 'Minor Creditor'),
      (956016, FALSE, 'Mr', 'Daniel', 'Hayes', NULL, 956901, 'Minor Creditor'),
      (956017, NULL, 'Mr', 'Oliver', 'Hughes', NULL, 956901, 'Minor Creditor'),
      (956018, FALSE, 'Ms', 'Sarah', 'Walker', NULL, 956901, 'Minor Creditor'),
      (956019, FALSE, 'Mr', 'Matthew', 'Lewis', NULL, 956901, 'Minor Creditor'),
      (956020, FALSE, 'Ms', 'Alice', 'Turner', NULL, 956901, 'Minor Creditor'),
      (956111, FALSE, 'Mr', 'David', 'Turner', NULL, 956901, 'Respondent'),
      (9007199254750995, FALSE, 'Ms', 'Emily', 'Brown', NULL, 956901, 'Minor Creditor')
  ) fixture(id, organisation, title, forenames, surname, organisation_name, country_id, account_type);

INSERT INTO public.creditor_accounts
    (creditor_account_id, business_unit_id, account_number, creditor_account_type, minor_creditor_party_id,
     from_suspense, hold_payout, pay_by_bacs, bank_account_name, bank_sort_code,
     bank_account_number, bank_account_reference, non_uk_bank_detail, version_number)
SELECT fixture.id, fixture.business_unit_id, fixture.account_number,
       fixture.account_type::public.t_creditor_account_type_enum, fixture.party_id,
       FALSE, FALSE, fixture.id = 956004,
       CASE WHEN fixture.id IN (956003, 956004, 956009) THEN NULL ELSE 'Helen Carter' END,
       CASE WHEN fixture.id IN (956003, 956004, 956009) THEN NULL ELSE '112233' END,
       CASE WHEN fixture.id IN (956003, 956004, 956009) THEN NULL ELSE '12345678' END,
       CASE WHEN fixture.id IN (956003, 956004, 956008, 956009) THEN NULL ELSE 'MAINTENANCE' END,
       CASE WHEN fixture.id = 956003 THEN
           '{"account_name":"Rachel Collins","payment_reference":"MAINTENANCE","bic_or_swift_code":"BNPAFRPP",
             "iban":"FR123456789","bank_name":"Banque du Rhone","branch_code_or_sort_code":"1234",
             "account_number":"987654321"}'::json
           WHEN fixture.id = 956009 THEN '{"account_name":["SYNTHETIC_PRIVATE_BANK"]}'::json
           ELSE NULL END,
       CASE WHEN fixture.id = 9007199254750993 THEN 9007199254750997 ELSE 7 END
  FROM (VALUES
      (956001::bigint, 31961::smallint, '26000901A', 'MN', 956011::bigint),
      (956002, 31961, '26000902B', 'MN', 956012),
      (956003, 31961, '26000903C', 'MN', 956013),
      (956004, 31961, '26000904D', 'MN', 956014),
      (956005, 31961, '26000905E', 'MJ', 956015),
      (956006, 31962, '26000906F', 'MN', 956016),
      (956007, 31961, '26000907G', 'MN', 956017),
      (956008, 31961, '26000908H', 'MN', 956018),
      (956009, 31961, '26000909J', 'MN', 956019),
      (956010, 31961, '26000910K', 'MN', 956020),
      (9007199254750993, 31961, '26000911L', 'MN', 9007199254750995)
  ) fixture(id, business_unit_id, account_number, account_type, party_id);

INSERT INTO public.respondent_accounts
    (respondent_account_id, business_unit_id, account_number, application_id, account_balance, orders_balance,
     orders_amount, payment_period, total_arrears, account_status, last_movement_date, date_arrears_last_updated,
     allow_cheques, cheque_clearance_period, credit_trans_clearance_period, casefile_type,
     interest_flag, indexation, payment_arrangement, version_number)
VALUES (956101, 31961, '26956999Z', 31961, 0, 0, 0, 'Monthly', 0, 'L',
        TIMESTAMP '2026-12-11 12:00:00', TIMESTAMP '2026-12-11 12:00:00', FALSE, 0, 0,
        'REMO In', FALSE, 'None', 'Court', 7);

INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (956201, 956101, 956111, 'Respondent'), (956202, 956101, 956010, 'Applicant');
