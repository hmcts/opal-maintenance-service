-- PO-11792 synthetic update fixtures over migrated tables; never a Flyway migration.
DO $fixture$
BEGIN
    IF EXISTS(SELECT 1 FROM public.business_units WHERE business_unit_id IN (31971,31972))
        OR EXISTS(SELECT 1 FROM public.countries WHERE country_id IN (957021,957022))
        OR EXISTS(SELECT 1 FROM public.maintenance_applications WHERE application_id=31971)
        OR EXISTS(SELECT 1 FROM public.creditor_accounts WHERE creditor_account_id BETWEEN 957001 AND 957099
            OR creditor_account_id=9007199254751993)
        OR EXISTS(SELECT 1 FROM public.parties WHERE party_id BETWEEN 957101 AND 957199
            OR party_id=9007199254751995)
        OR EXISTS(SELECT 1 FROM public.respondent_accounts WHERE respondent_account_id IN (957301,957302))
        OR EXISTS(SELECT 1 FROM public.respondent_account_parties
            WHERE respondent_account_party_id BETWEEN 957411 AND 957422)
        OR EXISTS(SELECT 1 FROM public.aliases WHERE alias_id=957431) THEN
        RAISE EXCEPTION 'PO-11792 setup refused existing fixture identities';
    END IF;
END;
$fixture$;

INSERT INTO public.business_units
    (business_unit_id,business_unit_code,business_unit_name,business_unit_type,opal_domain,welsh_language)
VALUES (31971,'MCU1','Worcester Maintenance','Accounting Division','MAINTENANCE',false),
       (31972,'MCU2','Hereford Maintenance','Accounting Division','MAINTENANCE',false);
INSERT INTO public.countries (country_id,cjs_code,country_name,date_used_from,active)
VALUES (957021,31971,'United Kingdom',DATE '2000-01-01',true),
       (957022,31972,'France',DATE '2000-01-01',true);
INSERT INTO public.maintenance_applications
    (application_id,application_code,application_title,application_group,active,date_used_from)
VALUES (31971,'MCUPDT','Minor Creditor update verification','Maintenance',true,DATE '2026-01-01');

INSERT INTO public.parties
    (party_id,organisation,title,forenames,surname,organisation_name,address_line_1,address_line_2,
     address_line_3,postcode,country_id,restrict_personal_information,restriction_reason,account_type,
     birth_date,email_1,foreign_authority_reference,last_changed_date)
SELECT f.id,f.organisation,f.title,f.forenames,f.surname,f.organisation_name,'24 Willow Road',NULL,
       'Worcester','WR1 2AB',957021,true,'SYNTHETIC_RETAINED_REASON',f.account_type::public.t_party_account_type_enum,
       DATE '1985-04-17','synthetic@example.invalid','SYNTHETIC_RETAINED_AUTHORITY',TIMESTAMP '2026-12-01 10:00:00'
FROM (VALUES
    (957101::bigint,false,'Ms','Sarah Louise','Bennett',NULL,'Minor Creditor'),
    (957102,true,NULL,NULL,NULL,'Willow Support Trust','Minor Creditor'),
    (957103,false,'Mr','Thomas James','Hughes',NULL,'Minor Creditor'),
    (957104,false,'Ms','Alice','Turner',NULL,'Minor Creditor'),
    (957105,true,NULL,NULL,NULL,'Westbrook Family Support','Minor Creditor'),
    (957106,false,'Mr','Daniel','Hayes',NULL,'Minor Creditor'),
    (957107,false,'Ms','Tara','Evans',NULL,'Minor Creditor'),
    (957108,false,'Mr','David','Lewis',NULL,'Minor Creditor'),
    (957109,NULL,'Mr','Oliver','Hughes',NULL,'Minor Creditor'),
    (957191,false,'Mr','James','Turner',NULL,'Respondent'),
    (957192,false,'Mr','Robert','Evans',NULL,'Respondent'),
    (9007199254751995,false,'Ms','Emily','Brown',NULL,'Minor Creditor')
) f(id,organisation,title,forenames,surname,organisation_name,account_type);

INSERT INTO public.creditor_accounts
    (creditor_account_id,business_unit_id,account_number,creditor_account_type,minor_creditor_party_id,
     from_suspense,hold_payout,pay_by_bacs,bank_account_name,bank_sort_code,bank_account_number,
     bank_account_reference,non_uk_bank_detail,version_number,last_changed_date)
SELECT f.id,f.business_unit_id,f.account_number,f.account_type::public.t_creditor_account_type_enum,f.party_id,
       false,false,f.id NOT IN (957002,957003),
       CASE WHEN f.id IN (957002,957003) THEN NULL ELSE 'Sarah Bennett' END,
       CASE WHEN f.id IN (957002,957003) THEN NULL ELSE '112233' END,
       CASE WHEN f.id IN (957002,957003) THEN NULL ELSE '12345678' END,
       CASE WHEN f.id IN (957002,957003) THEN NULL ELSE 'MAINTENANCE' END,
       CASE WHEN f.id=957002 THEN '{"account_name":"Willow Trust","payment_reference":"SUPPORT",
           "bic_or_swift_code":"ABCDEFGH","iban":"FR761234567890","bank_name":"Banque Exemple",
           "branch_code_or_sort_code":"1234","account_number":"123456789012"}'::json ELSE NULL END,
       CASE WHEN f.id=9007199254751993 THEN 9007199254751997 ELSE 7 END,TIMESTAMP '2026-12-01 10:00:00'
FROM (VALUES
    (957001::bigint,31971::smallint,'26009701A','MN',957101::bigint),
    (957002,31971,'26009702B','MN',957102),
    (957003,31971,'26009703C','MN',957103),
    (957004,31971,'26009704D','MN',957104),
    (957005,31971,'26009705E','MN',957105),
    (957006,31972,'26009706F','MN',957106),
    (957007,31971,'26009707G','CF',957107),
    (957008,31971,'26009708H','MJ',957108),
    (957009,31971,'26009709J','MN',957109),
    (9007199254751993,31971,'26009710K','MN',9007199254751995)
) f(id,business_unit_id,account_number,account_type,party_id);

INSERT INTO public.respondent_accounts
    (respondent_account_id,business_unit_id,account_number,application_id,account_balance,orders_balance,
     orders_amount,payment_period,total_arrears,account_status,last_movement_date,date_arrears_last_updated,
     allow_cheques,cheque_clearance_period,credit_trans_clearance_period,casefile_type,interest_flag,indexation,
     payment_arrangement,version_number)
VALUES (957301,31971,'26957301Z',31971,0,0,0,'Monthly',0,'L',TIMESTAMP '2026-12-01 10:00:00',
        TIMESTAMP '2026-12-01 10:00:00',false,0,0,'REMO In',false,'None','Court',7),
       (957302,31971,'26957302Z',31971,0,0,0,'Monthly',0,'L',TIMESTAMP '2026-12-01 10:00:00',
        TIMESTAMP '2026-12-01 10:00:00',false,0,0,'REMO In',false,'None','Court',7);
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
VALUES (957411,957301,957191,'Respondent'),(957412,957302,957192,'Respondent'),
       (957421,957301,957004,'Applicant'),(957422,957302,957005,'Applicant');
INSERT INTO public.aliases (alias_id,party_id,sequence_number,forenames,surname)
VALUES (957431,957104,1,'Alice','Bennett');
