/**
 * OPAL Program
 *
 * MODULE      : respondent-party-replacement-test-data.sql
 * DESCRIPTION : Synthetic PO-11786 account graph; only for isolated tests.
 *
 * CHANGE HISTORY:
 * Date        Author    Ticket    Nature of Change
 * ----------  --------  --------  ----------------------------------------
 * 30/11/2026  tonymort  PO-11786  Initial provisional audit provider test coverage.
 */


INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
VALUES (930021, 31013, 'United Kingdom', DATE '2000-01-01', true),
       (930022, 31014, 'France', DATE '2000-01-01', true);
INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, opal_domain, welsh_language)
VALUES (31003, 'P786', 'West Midlands test unit', 'Accounting Division', 'MAINTENANCE', false);
INSERT INTO public.maintenance_applications
    (application_id, application_code, application_title, application_group, active, date_used_from)
VALUES (31003, 'P11786', 'Account amendment test application', 'Test', true, DATE '2026-01-01');
INSERT INTO public.debtor_detail
    (debtor_detail_id, employer_name, employer_address_line_1, employer_address_line_2, employer_address_line_3,
     employer_postcode, employer_country_id,
     employee_reference, employer_email, employer_telephone, other_personal_information)
VALUES (930301, 'Westbrook Engineering Ltd', 'Unit 5', 'Riverside Business Park', 'Birmingham', 'B24 9QR', 930021,
        'EMP-04217', 'payroll.westbrook@example.com', '01632 960042', 'Prefers correspondence by email.');
INSERT INTO public.third_party_contact
    (third_party_contact_id, name_organisation, relationship, reference, address_line_1, address_line_2, address_line_3, postcode, country, version_number)
VALUES (930401, 'Harriet Evans', 'Solicitor', 'HE/DT/2026/014', 'Kingswell Solicitors', '18 Market Street', 'Birmingham', 'B3 2LF', 930021, 2);
INSERT INTO public.parties
    (party_id, organisation, title, forenames, surname, birth_date, national_insurance_number,
     address_line_1, address_line_2, address_line_3, postcode, country_id, email_1,
     main_telephone_number, restrict_personal_information, account_type, last_changed_date)
VALUES
    (930011, false, 'Mr', 'Daniel James', 'Turner', DATE '1986-04-17', 'AB123456C',
     '34 Willow Road', 'Edgbaston', 'Birmingham', 'B15 2QP', 930021, 'daniel.turner@example.com',
     '07700 900123', false, 'Respondent', TIMESTAMP '2026-11-01 09:00:00'),
    (930012, false, 'Ms', 'Rebecca Louise', 'Bennett', DATE '1989-08-21', NULL,
     '12 Orchard Close', NULL, 'Worcester', 'WR1 2AB', 930021, 'rebecca.bennett@example.com',
     '07700 900456', false, 'Respondent', TIMESTAMP '2026-11-01 09:00:00');
INSERT INTO public.respondent_accounts
    (respondent_account_id, business_unit_id, debtor_detail_id, third_party_contact_id, account_number, application_id,
     account_balance, orders_balance, orders_amount, payment_period, total_arrears, account_status,
     last_movement_date, date_arrears_last_updated, allow_cheques, cheque_clearance_period,
     credit_trans_clearance_period, casefile_type, interest_flag, indexation, payment_arrangement, version_number)
VALUES
    (930001, 31003, 930301, 930401, 'TEST-P11786-1', 31003, 123.45, 0, 0, 'Monthly', 0, 'L',
     TIMESTAMP '2026-11-01 09:00:00', TIMESTAMP '2026-11-01 09:00:00', false, 0, 0,
     'REMO In', false, 'None', 'Court', 7),
    (930002, 31003, NULL, NULL, 'TEST-P11786-2', 31003, 45.67, 0, 0, 'Monthly', 0, 'L',
     TIMESTAMP '2026-11-01 09:00:00', TIMESTAMP '2026-11-01 09:00:00', false, 0, 0,
     'REMO In', false, 'None', 'Court', 1);
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (930101, 930001, 930011, 'Respondent'), (930102, 930002, 930012, 'Respondent');
INSERT INTO public.aliases (alias_id, party_id, sequence_number, forenames, surname)
VALUES (930501, 930011, 1, 'Daniel James', 'Taylor');
