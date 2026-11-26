-- Entirely synthetic, explicitly owned Party integration graph. Never load in a shared environment.
INSERT INTO public.business_units
    (business_unit_id,business_unit_code,business_unit_name,business_unit_type,opal_domain,welsh_language)
VALUES (31002,'SYN2','Synthetic Party BU','Accounting Division','MAINTENANCE',FALSE);
INSERT INTO public.maintenance_applications
    (application_id,application_code,application_title,application_group,active,date_used_from)
VALUES (31002,'SYNPARTY','Synthetic Party application','Synthetic',TRUE,DATE '2026-01-01');
INSERT INTO public.countries (country_id,cjs_code,country_name,date_used_from,active) VALUES
    (920021,31002,'Synthetic Country',DATE '2026-01-01',TRUE),
    (920022,31003,'Synthetic Work Country',DATE '2026-01-01',TRUE),
    (920023,31004,'Synthetic Contact Country',DATE '2026-01-01',TRUE);
INSERT INTO public.debtor_detail (
    debtor_detail_id,employer_name,employer_address_line_1,employer_address_line_2,employer_address_line_3,
    employer_address_line_4,employer_address_line_5,employer_postcode,employer_country_id,employee_reference,
    employer_email,employer_telephone,other_personal_information
) VALUES (920301,'Synthetic Employer','Synthetic Work 1','Synthetic Work 2','Synthetic Work 3',
    'Synthetic Work 4','Synthetic Work 5','ZZ1 1ZZ',920022,'Synthetic Employee',
    'employer@example.com','01632 960003','Synthetic other information');
INSERT INTO public.third_party_contact (
    third_party_contact_id,name_organisation,relationship,reference,address_line_1,address_line_2,address_line_3,
    address_line_4,address_line_5,postcode,country,version_number
) VALUES (920401,'Synthetic Contact','Synthetic relation','Synthetic contact reference','Synthetic Contact 1',
    'Synthetic Contact 2','Synthetic Contact 3','Synthetic Contact 4','Synthetic Contact 5','ZZ2 2ZZ',920023,2);
INSERT INTO public.parties (
    party_id,organisation,title,forenames,surname,birth_date,national_insurance_number,
    address_line_1,address_line_2,address_line_3,address_line_4,address_line_5,postcode,country_id,
    email_1,email_2,main_telephone_number,other_telephone_number,telephone_home,
    restrict_personal_information,restriction_reason,account_type
) VALUES (920011,FALSE,'Mr','Synthetic','Respondent',DATE '2000-03-01','SYNTHETIC',
    'Synthetic Address 1','Synthetic Address 2','Synthetic Address 3','Synthetic Address 4','Synthetic Address 5',
    'ZZ3 3ZZ',920021,'primary@example.com','secondary@example.com','01632 960001','01632 960002',
    'SYNTHETIC_OLD_PHONE',TRUE,'Synthetic restriction reason','Respondent');
INSERT INTO public.respondent_accounts (
    respondent_account_id,business_unit_id,debtor_detail_id,third_party_contact_id,account_number,application_id,
    account_balance,orders_balance,orders_amount,payment_period,total_arrears,account_status,
    last_movement_date,date_arrears_last_updated,allow_cheques,cheque_clearance_period,
    credit_trans_clearance_period,casefile_type,interest_flag,indexation,payment_arrangement,version_number
) VALUES (920001,31002,920301,920401,'SYNTHETIC-PARTY',31002,123.45,0,0,'Monthly',0,'L',
    TIMESTAMP '2026-02-28 23:59:58',TIMESTAMP '2026-02-28 23:59:58',FALSE,0,0,'REMO In',FALSE,'None','Court',7),
    (920002,31002,NULL,NULL,'SYNTHETIC-DECOY',31002,0,0,0,'Monthly',0,'L',
    TIMESTAMP '2026-02-28 23:59:58',TIMESTAMP '2026-02-28 23:59:58',FALSE,0,0,'REMO In',FALSE,'None','Court',1);
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
VALUES (920101,920001,920011,'Respondent');
