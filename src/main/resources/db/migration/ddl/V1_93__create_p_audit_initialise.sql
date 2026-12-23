CREATE PROCEDURE public.p_audit_initialise(
    IN pi_associated_account_id BIGINT,
    IN pi_record_type public.t_associated_record_type_enum
)
LANGUAGE plpgsql
AS $$
/**
 * OPAL Program
 *
 * MODULE      : p_audit_initialise
 *
 * DESCRIPTION : Capture the account before amendment on the caller's connection.
 *
 * PARAMETERS  : IN pi_associated_account_id - Authorised Respondent or Creditor account ID.
 *             : IN pi_record_type           - Account projection to capture.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 22/12/2026  Chris Larkin  PO-11799      Create account audit initialisation.
 */
DECLARE
    c_procedure_name CONSTANT TEXT := 'public.p_audit_initialise';
    v_record_count            BIGINT;

BEGIN
    -- Validate input parameters
    IF pi_associated_account_id IS NULL THEN
        RAISE EXCEPTION USING
            ERRCODE = 'P2001',
            MESSAGE = FORMAT('%s: Cannot capture audit snapshot. Associated account ID cannot be null.',
                c_procedure_name);
    END IF;

    IF pi_record_type IS NULL OR pi_record_type NOT IN ('respondent_accounts', 'creditor_accounts') THEN
        RAISE EXCEPTION USING
            ERRCODE = 'P2002',
            MESSAGE = FORMAT('%s: Cannot capture audit snapshot. Invalid record type. Must be respondent_accounts or creditor_accounts.',
                c_procedure_name),
            DETAIL = FORMAT('pi_record_type = %s', COALESCE(pi_record_type::TEXT, '<NULL>'));
    END IF;

    IF pi_record_type = 'respondent_accounts' THEN
        -- Drop temp table if it exists from a previous call in this session.
        DROP TABLE IF EXISTS pg_temp.temp_respondent_account_amendment_list;

        -- Create temporary table for respondent accounts
        CREATE TEMP TABLE temp_respondent_account_amendment_list AS
        SELECT respondent_account_id,
               casefile_type,
               account_comment,
               remo_reference,
               ca_reference,
               central_authority_id,
               party_party_id,
               party_surname,
               party_forenames,
               party_title,
               party_birth_date,
               party_national_insurance_number,
               party_address_line_1,
               party_address_line_2,
               party_address_line_3,
               party_address_line_4,
               party_address_line_5,
               party_postcode,
               party_country_id,
               party_email_1,
               party_email_2,
               party_restrict_personal_information,
               party_main_telephone_number,
               party_other_telephone_number,
               alias_1_alias_id,
               alias_1_forenames,
               alias_1_surname,
               alias_2_alias_id,
               alias_2_forenames,
               alias_2_surname,
               alias_3_alias_id,
               alias_3_forenames,
               alias_3_surname,
               alias_4_alias_id,
               alias_4_forenames,
               alias_4_surname,
               alias_5_alias_id,
               alias_5_forenames,
               alias_5_surname,
               debtor_detail_id,
               employer_name,
               employer_address_line_1,
               employer_address_line_2,
               employer_address_line_3,
               employer_address_line_4,
               employer_address_line_5,
               employer_postcode,
               employer_country_id,
               employee_reference,
               employer_telephone,
               employer_email,
               third_party_third_party_contact_id,
               third_party_name_organisation,
               third_party_relationship,
               third_party_reference,
               third_party_address_line_1,
               third_party_address_line_2,
               third_party_address_line_3,
               third_party_address_line_4,
               third_party_address_line_5,
               third_party_postcode,
               third_party_country
          FROM public.v_audit_respondent_accounts
         WHERE respondent_account_id = pi_associated_account_id;

        GET DIAGNOSTICS v_record_count = ROW_COUNT;

        IF v_record_count = 0 THEN
            RAISE EXCEPTION USING
                ERRCODE = 'P2003',
                MESSAGE = FORMAT('%s: Cannot capture audit snapshot. No respondent account found for the supplied ID.',
                    c_procedure_name),
                DETAIL = FORMAT('pi_associated_account_id = %s', pi_associated_account_id);
        END IF;
    ELSE
        -- Drop temp table if it exists from a previous call in this session.
        DROP TABLE IF EXISTS pg_temp.temp_creditor_account_amendment_list;

        -- Create temporary table for creditor accounts
        CREATE TEMP TABLE temp_creditor_account_amendment_list AS
        SELECT creditor_account_id,
               bank_sort_code,
               bank_account_number,
               bank_account_name,
               bank_account_reference,
               non_uk_bank_detail,
               party_party_id,
               party_organisation_name,
               party_foreign_authority_reference,
               party_surname,
               party_forenames,
               party_title,
               party_birth_date,
               party_address_line_1,
               party_address_line_2,
               party_address_line_3,
               party_address_line_4,
               party_address_line_5,
               party_postcode,
               party_country_id,
               party_email_1,
               party_email_2,
               party_restrict_personal_information,
               party_main_telephone_number,
               party_other_telephone_number,
               alias_1_alias_id,
               alias_1_forenames,
               alias_1_surname,
               alias_2_alias_id,
               alias_2_forenames,
               alias_2_surname,
               alias_3_alias_id,
               alias_3_forenames,
               alias_3_surname,
               alias_4_alias_id,
               alias_4_forenames,
               alias_4_surname,
               alias_5_alias_id,
               alias_5_forenames,
               alias_5_surname,
               third_party_third_party_contact_id,
               third_party_name_organisation,
               third_party_relationship,
               third_party_reference,
               third_party_address_line_1,
               third_party_address_line_2,
               third_party_address_line_3,
               third_party_address_line_4,
               third_party_address_line_5,
               third_party_postcode,
               third_party_country
          FROM public.v_audit_creditor_accounts
         WHERE creditor_account_id = pi_associated_account_id;

        GET DIAGNOSTICS v_record_count = ROW_COUNT;

        IF v_record_count = 0 THEN
            RAISE EXCEPTION USING
                ERRCODE = 'P2004',
                MESSAGE = FORMAT('%s: Cannot capture audit snapshot. No creditor account found for the supplied ID.',
                    c_procedure_name),
                DETAIL = FORMAT('pi_associated_account_id = %s', pi_associated_account_id);
        END IF;
    END IF;

EXCEPTION
    WHEN SQLSTATE 'P2001' OR SQLSTATE 'P2002' OR SQLSTATE 'P2003' OR SQLSTATE 'P2004' THEN
        RAISE NOTICE 'SQLSTATE % - %', SQLSTATE, SQLERRM;

        RAISE;
    WHEN OTHERS THEN
        RAISE NOTICE 'Unexpected error in %: SQLSTATE %', c_procedure_name, SQLSTATE;

        RAISE;
END;
$$;

COMMENT ON PROCEDURE public.p_audit_initialise(BIGINT, public.t_associated_record_type_enum) IS
    'Take a snapshot of the account''s auditable amendment data fields before it is amended';
