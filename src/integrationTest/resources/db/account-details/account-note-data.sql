-- PO-11796 fictional fixtures over the official migrations; never a Flyway migration.
DO $fixture$
BEGIN
    IF EXISTS (SELECT 1 FROM public.business_units WHERE business_unit_id IN (31981,31982))
        OR EXISTS (SELECT 1 FROM public.maintenance_applications WHERE application_id=31981)
        OR EXISTS (SELECT 1 FROM public.respondent_accounts
                   WHERE respondent_account_id IN (958001,958002,9007199254760001))
        OR EXISTS (SELECT 1 FROM public.creditor_accounts
                   WHERE creditor_account_id BETWEEN 958101 AND 958105 OR creditor_account_id=9007199254760003)
        OR EXISTS (SELECT 1 FROM public.respondent_account_parties
                   WHERE respondent_account_party_id BETWEEN 958401 AND 958403) THEN
        RAISE EXCEPTION 'PO-11796 setup refused existing fixture identities';
    END IF;
END;
$fixture$;

INSERT INTO public.business_units
    (business_unit_id,business_unit_code,business_unit_name,business_unit_type,opal_domain,welsh_language)
VALUES (31981,'NT01','Gloucester Maintenance','Accounting Division','MAINTENANCE',false),
       (31982,'NT02','Cheltenham Maintenance','Accounting Division','MAINTENANCE',false);

INSERT INTO public.maintenance_applications
    (application_id,application_code,application_title,application_group,active,date_used_from)
VALUES (31981,'NOTES','Account note verification','Maintenance',true,DATE '2026-01-01');

INSERT INTO public.respondent_accounts
    (respondent_account_id,business_unit_id,account_number,application_id,account_balance,orders_balance,
     orders_amount,payment_period,total_arrears,account_status,last_movement_date,date_arrears_last_updated,
     allow_cheques,cheque_clearance_period,credit_trans_clearance_period,casefile_type,interest_flag,indexation,
     payment_arrangement,version_number)
VALUES (958001,31981,'26958001Z',31981,0,0,0,'Monthly',0,'L',TIMESTAMP '2026-12-01 10:00:00',
        TIMESTAMP '2026-12-01 10:00:00',false,0,0,'REMO In',false,'None','Court',7),
       (958002,31982,'26958002Z',31981,0,0,0,'Monthly',0,'L',TIMESTAMP '2026-12-01 10:00:00',
        TIMESTAMP '2026-12-01 10:00:00',false,0,0,'REMO In',false,'None','Court',7),
       (9007199254760001,31981,'26958003Z',31981,0,0,0,'Monthly',0,'L',TIMESTAMP '2026-12-01 10:00:00',
        TIMESTAMP '2026-12-01 10:00:00',false,0,0,'REMO In',false,'None','Court',7);

INSERT INTO public.creditor_accounts
    (creditor_account_id,business_unit_id,account_number,creditor_account_type,
     from_suspense,hold_payout,pay_by_bacs,version_number)
VALUES (958101,31981,'26958101A','MN',false,false,false,7),
       (958102,31981,'26958102B','MN',false,false,false,7),
       (958103,31981,'26958103C','MN',false,false,false,7),
       (958104,31981,'26958104D','CF',false,false,false,7),
       (958105,31982,'26958105E','MN',false,false,false,7),
       (9007199254760003,31981,'26958106F','MN',false,false,false,7);

-- Duplicate Applicant links must not multiply the unique shared receiving-account snapshot.
INSERT INTO public.respondent_account_parties
    (respondent_account_party_id,respondent_account_id,associated_account_id,association_type)
VALUES (958401,958001,958101,'Applicant'),
       (958402,958001,958103,'Applicant'),
       (958403,958001,958103,'Applicant');

INSERT INTO public.notes
    (note_type,associated_record_type,associated_record_id,note_text,posted_date,posted_by,posted_by_name)
VALUES ('MN','respondent_accounts','958001','Imported maintenance note.',
        TIMESTAMP '2026-01-01 10:00:00','LEGACY','Legacy import');
