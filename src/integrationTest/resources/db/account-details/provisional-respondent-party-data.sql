-- Explicit one-time extension of the existing synthetic Header sample, isolated dev DB only.
-- Execute with ON_ERROR_STOP and --single-transaction after provisional-respondent-party.sql.
DO $$
BEGIN
    -- Hold the verified synthetic account/association until the final reference update.
    PERFORM 1 FROM public.respondent_accounts a
        JOIN public.respondent_account_parties r ON r.respondent_account_id=a.respondent_account_id
        WHERE a.respondent_account_id=900001 AND r.respondent_account_party_id=900101
          AND r.associated_account_id=900011 AND r.association_type='Respondent'
          AND a.debtor_detail_id IS NULL AND a.third_party_contact_id IS NULL
        FOR UPDATE OF a,r;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Expected unchanged synthetic Header graph is absent or already extended';
    END IF;
    UPDATE public.parties SET email_1='primary@example.com', email_2='secondary@example.com',
        main_telephone_number='01632 960001', other_telephone_number='01632 960002'
    WHERE party_id=900011 AND email_1 IS NULL AND email_2 IS NULL
        AND main_telephone_number IS NULL AND other_telephone_number IS NULL;
    IF NOT FOUND THEN
        RAISE EXCEPTION 'Synthetic Header Party is absent or contact values already exist';
    END IF;
END $$;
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
UPDATE public.respondent_accounts SET debtor_detail_id=920301,third_party_contact_id=920401
WHERE respondent_account_id=900001;
INSERT INTO public.aliases (alias_id,party_id,sequence_number,forenames,surname)
VALUES (920201,900011,1,'Synthetic','Alias');
