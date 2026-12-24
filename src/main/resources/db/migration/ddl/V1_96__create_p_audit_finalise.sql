CREATE PROCEDURE public.p_audit_finalise(
    IN pi_associated_account_id BIGINT,
    IN pi_record_type public.t_associated_record_type_enum,
    IN pi_business_unit_id SMALLINT,
    IN pi_amended_by VARCHAR(20),
    IN pi_function_code VARCHAR(30)
)
LANGUAGE plpgsql
AS $$
/**
 * OPAL Program
 *
 * MODULE      : p_audit_finalise
 *
 * DESCRIPTION : Record one amendment per changed item, then remove the snapshot.
 *
 * PARAMETERS  : IN pi_associated_account_id - Authorised Respondent or Creditor account ID.
 *             : IN pi_record_type           - Account type passed to Initialise.
 *             : IN pi_business_unit_id      - Required Business Unit ID.
 *             : IN pi_amended_by            - Required user ID of the person making the change.
 *             : IN pi_function_code         - Account Details function code.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 23/12/2026  Chris Larkin  PO-11798      Create account audit finalisation.
 */
DECLARE
    c_procedure_name     CONSTANT TEXT := 'public.p_audit_finalise';

    v_snapshot_respondent_record  public.v_audit_respondent_accounts%ROWTYPE;
    v_current_respondent_record   public.v_audit_respondent_accounts%ROWTYPE;
    v_snapshot_creditor_record    public.v_audit_creditor_accounts%ROWTYPE;
    v_current_creditor_record     public.v_audit_creditor_accounts%ROWTYPE;

    v_snapshot_id                 BIGINT;
    v_respondent                  BOOLEAN;
    v_applicant                   BOOLEAN;
    v_organisation                BOOLEAN;

    v_old_bank_account_type       TEXT;
    v_new_bank_account_type       TEXT;

    v_amendments                  RECORD;
    v_changed_items               REFCURSOR;
    v_old                         TEXT;
    v_new                         TEXT;
    v_code                        SMALLINT;
    v_utc                         TIMESTAMP := CURRENT_TIMESTAMP AT TIME ZONE 'UTC';

BEGIN
    -- Validate input parameters
    IF pi_associated_account_id IS NULL THEN
        RAISE EXCEPTION USING ERRCODE = 'P2001',
            MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. Associated account ID cannot be null.', c_procedure_name);
    END IF;

    IF pi_record_type IS NULL OR pi_record_type NOT IN ('respondent_accounts', 'creditor_accounts') THEN
        RAISE EXCEPTION USING ERRCODE = 'P2002',
            MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. Invalid record type. Must be respondent_accounts or creditor_accounts.', c_procedure_name),
            DETAIL = FORMAT('pi_record_type = %s', COALESCE(pi_record_type::TEXT, '<NULL>'));
    END IF;

    IF pi_business_unit_id IS NULL THEN
        RAISE EXCEPTION USING ERRCODE = 'P2005',
            MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. Business Unit ID cannot be null.', c_procedure_name);
    END IF;

    IF pi_amended_by IS NULL THEN
        RAISE EXCEPTION USING ERRCODE = 'P2006',
            MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. User ID cannot be null.', c_procedure_name);
    END IF;

    v_respondent := pi_record_type = 'respondent_accounts';

    -- Retrieve the snapshot and account ID
    BEGIN

        IF v_respondent THEN
            SELECT s.* INTO STRICT v_snapshot_respondent_record
              FROM pg_temp.temp_respondent_account_amendment_list s;

            v_snapshot_id := v_snapshot_respondent_record.respondent_account_id;
        ELSE
            SELECT s.* INTO STRICT v_snapshot_creditor_record
              FROM pg_temp.temp_creditor_account_amendment_list s;

            v_snapshot_id := v_snapshot_creditor_record.creditor_account_id;
        END IF;

    EXCEPTION
        WHEN UNDEFINED_TABLE OR NO_DATA_FOUND THEN
            RAISE EXCEPTION USING ERRCODE = 'P2007',
                MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. The temporary snapshot table is missing or empty. Call p_audit_initialise before changing the account.', c_procedure_name),
                DETAIL = FORMAT('pi_record_type = %s', pi_record_type);
    END;

    -- Confirm that the snapshot belongs to the requested account
    IF v_snapshot_id IS DISTINCT FROM pi_associated_account_id THEN
        RAISE EXCEPTION USING ERRCODE = 'P2008',
            MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. The audit snapshot does not match the supplied account ID.', c_procedure_name),
            DETAIL = FORMAT('pi_record_type = %s, pi_associated_account_id = %s', pi_record_type, pi_associated_account_id);
    END IF;

    -- Retrieve the current account values from the audit view for comparison with the snapshot
    BEGIN
        IF v_respondent THEN
            SELECT a.* INTO STRICT v_current_respondent_record
              FROM public.v_audit_respondent_accounts a
             WHERE a.respondent_account_id = pi_associated_account_id;
        ELSE
            SELECT a.* INTO STRICT v_current_creditor_record
              FROM public.v_audit_creditor_accounts a
             WHERE a.creditor_account_id = pi_associated_account_id;
        END IF;
    EXCEPTION
        WHEN NO_DATA_FOUND THEN
            IF v_respondent THEN
                RAISE EXCEPTION USING ERRCODE = 'P2003',
                    MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. No respondent account found for the supplied ID.', c_procedure_name),
                    DETAIL = FORMAT('pi_associated_account_id = %s', pi_associated_account_id);
            ELSE
                RAISE EXCEPTION USING ERRCODE = 'P2004',
                    MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. No creditor account found for the supplied ID.', c_procedure_name),
                    DETAIL = FORMAT('pi_associated_account_id = %s', pi_associated_account_id);
            END IF;
    END;

    -- Identify which Creditor fields to audit and work out the old and new bank types
    IF NOT v_respondent THEN
        -- The Applicant link and party type determine which changes to record.
        SELECT EXISTS (
                       SELECT 1
                         FROM public.respondent_account_parties rap
                        WHERE rap.association_type = 'Applicant'
                          AND rap.associated_account_id = pi_associated_account_id
                      ),
               p.organisation IS TRUE
          INTO STRICT v_applicant, v_organisation
          FROM public.parties p
         WHERE p.party_id = v_current_creditor_record.party_party_id;

        -- Ignore blank fields when working out the old and new bank types.
        v_old_bank_account_type := CASE
                                       WHEN COALESCE(
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.non_uk_bank_detail ->> 'account_name'), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.non_uk_bank_detail ->> 'bic_or_swift_code'), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.non_uk_bank_detail ->> 'iban'), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.non_uk_bank_detail ->> 'payment_reference'), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.non_uk_bank_detail ->> 'bank_name'), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.non_uk_bank_detail ->> 'branch_code_or_sort_code'), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.non_uk_bank_detail ->> 'account_number'), '')
                                                    ) IS NOT NULL
                                           THEN 'Non-UK Bank'

                                       WHEN COALESCE(
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.bank_account_name), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.bank_sort_code), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.bank_account_number), ''),
                                                     NULLIF(BTRIM(v_snapshot_creditor_record.bank_account_reference), '')
                                                    ) IS NOT NULL
                                           THEN 'UK Bank'

                                       ELSE 'None or not applicable'
                                   END;

        v_new_bank_account_type := CASE
                                       WHEN COALESCE(
                                                     NULLIF(BTRIM(v_current_creditor_record.non_uk_bank_detail ->> 'account_name'), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.non_uk_bank_detail ->> 'bic_or_swift_code'), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.non_uk_bank_detail ->> 'iban'), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.non_uk_bank_detail ->> 'payment_reference'), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.non_uk_bank_detail ->> 'bank_name'), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.non_uk_bank_detail ->> 'branch_code_or_sort_code'), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.non_uk_bank_detail ->> 'account_number'), '')
                                                    ) IS NOT NULL
                                           THEN 'Non-UK Bank'

                                       WHEN COALESCE(
                                                     NULLIF(BTRIM(v_current_creditor_record.bank_account_name), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.bank_sort_code), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.bank_account_number), ''),
                                                     NULLIF(BTRIM(v_current_creditor_record.bank_account_reference), '')
                                                    ) IS NOT NULL
                                           THEN 'UK Bank'

                                       ELSE 'None or not applicable'
                                   END;
    END IF;

    -- Select the changed items for the account being saved
    IF v_respondent THEN

        -- Respondent accounts
        OPEN v_changed_items FOR
            SELECT
                   auditable_data_items.item,
                   auditable_data_items.reference_type,
                   NULLIF(auditable_data_items.before_text, '') AS prior_value,
                   NULLIF(auditable_data_items.after_text, '')  AS saved_value
              FROM (
                    VALUES
                          ('Name', NULL, TRUE,
                              CONCAT_WS(' ',
                                  NULLIF(BTRIM(v_snapshot_respondent_record.party_title), ''),
                                  NULLIF(BTRIM(v_snapshot_respondent_record.party_forenames), ''),
                                  NULLIF(BTRIM(v_snapshot_respondent_record.party_surname), '')),
                              CONCAT_WS(' ',
                                  NULLIF(BTRIM(v_current_respondent_record.party_title), ''),
                                  NULLIF(BTRIM(v_current_respondent_record.party_forenames), ''),
                                  NULLIF(BTRIM(v_current_respondent_record.party_surname), ''))),
                          ('Date of birth', NULL, TRUE, TO_CHAR(v_snapshot_respondent_record.party_birth_date, 'YYYY-MM-DD'), TO_CHAR(v_current_respondent_record.party_birth_date, 'YYYY-MM-DD')),
                          ('National Insurance number', NULL, TRUE, v_snapshot_respondent_record.party_national_insurance_number::TEXT, v_current_respondent_record.party_national_insurance_number::TEXT),
                          ('Restrict personal information', NULL, TRUE,
                              CASE v_snapshot_respondent_record.party_restrict_personal_information
                                  WHEN TRUE THEN 'Yes'
                                  WHEN FALSE THEN 'No'
                              END,
                              CASE v_current_respondent_record.party_restrict_personal_information
                                  WHEN TRUE THEN 'Yes'
                                  WHEN FALSE THEN 'No'
                              END),
                          ('Address line 1', NULL, TRUE, v_snapshot_respondent_record.party_address_line_1::TEXT, v_current_respondent_record.party_address_line_1::TEXT),
                          ('Address line 2', NULL, TRUE, v_snapshot_respondent_record.party_address_line_2::TEXT, v_current_respondent_record.party_address_line_2::TEXT),
                          ('Address line 3', NULL, TRUE, v_snapshot_respondent_record.party_address_line_3::TEXT, v_current_respondent_record.party_address_line_3::TEXT),
                          ('Address line 4', NULL, TRUE, v_snapshot_respondent_record.party_address_line_4::TEXT, v_current_respondent_record.party_address_line_4::TEXT),
                          ('Address line 5', NULL, TRUE, v_snapshot_respondent_record.party_address_line_5::TEXT, v_current_respondent_record.party_address_line_5::TEXT),
                          ('Postcode', NULL, TRUE, v_snapshot_respondent_record.party_postcode::TEXT, v_current_respondent_record.party_postcode::TEXT),
                          ('Country', 'country', TRUE, v_snapshot_respondent_record.party_country_id::TEXT, v_current_respondent_record.party_country_id::TEXT),
                          ('Main email address', NULL, TRUE, v_snapshot_respondent_record.party_email_1::TEXT, v_current_respondent_record.party_email_1::TEXT),
                          ('Other email address', NULL, TRUE, v_snapshot_respondent_record.party_email_2::TEXT, v_current_respondent_record.party_email_2::TEXT),
                          ('Main telephone number', NULL, TRUE, v_snapshot_respondent_record.party_main_telephone_number::TEXT, v_current_respondent_record.party_main_telephone_number::TEXT),
                          ('Other telephone number', NULL, TRUE, v_snapshot_respondent_record.party_other_telephone_number::TEXT, v_current_respondent_record.party_other_telephone_number::TEXT),

                          ('Alias Name 1', NULL, TRUE,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_respondent_record.alias_1_forenames), ''), NULLIF(BTRIM(v_snapshot_respondent_record.alias_1_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_respondent_record.alias_1_forenames), ''), NULLIF(BTRIM(v_current_respondent_record.alias_1_surname), ''))),
                          ('Alias Name 2', NULL, TRUE,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_respondent_record.alias_2_forenames), ''), NULLIF(BTRIM(v_snapshot_respondent_record.alias_2_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_respondent_record.alias_2_forenames), ''), NULLIF(BTRIM(v_current_respondent_record.alias_2_surname), ''))),
                          ('Alias Name 3', NULL, TRUE,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_respondent_record.alias_3_forenames), ''), NULLIF(BTRIM(v_snapshot_respondent_record.alias_3_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_respondent_record.alias_3_forenames), ''), NULLIF(BTRIM(v_current_respondent_record.alias_3_surname), ''))),
                          ('Alias Name 4', NULL, TRUE,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_respondent_record.alias_4_forenames), ''), NULLIF(BTRIM(v_snapshot_respondent_record.alias_4_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_respondent_record.alias_4_forenames), ''), NULLIF(BTRIM(v_current_respondent_record.alias_4_surname), ''))),
                          ('Alias Name 5', NULL, TRUE,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_respondent_record.alias_5_forenames), ''), NULLIF(BTRIM(v_snapshot_respondent_record.alias_5_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_respondent_record.alias_5_forenames), ''), NULLIF(BTRIM(v_current_respondent_record.alias_5_surname), ''))),

                          ('Employer name', NULL, TRUE, v_snapshot_respondent_record.employer_name::TEXT, v_current_respondent_record.employer_name::TEXT),
                          ('Employee or employer reference', NULL, TRUE, v_snapshot_respondent_record.employee_reference::TEXT, v_current_respondent_record.employee_reference::TEXT),
                          ('Employer email address', NULL, TRUE, v_snapshot_respondent_record.employer_email::TEXT, v_current_respondent_record.employer_email::TEXT),
                          ('Employer telephone number', NULL, TRUE, v_snapshot_respondent_record.employer_telephone::TEXT, v_current_respondent_record.employer_telephone::TEXT),
                          ('Employer address line 1', NULL, TRUE, v_snapshot_respondent_record.employer_address_line_1::TEXT, v_current_respondent_record.employer_address_line_1::TEXT),
                          ('Employer address line 2', NULL, TRUE, v_snapshot_respondent_record.employer_address_line_2::TEXT, v_current_respondent_record.employer_address_line_2::TEXT),
                          ('Employer address line 3', NULL, TRUE, v_snapshot_respondent_record.employer_address_line_3::TEXT, v_current_respondent_record.employer_address_line_3::TEXT),
                          ('Employer address line 4', NULL, TRUE, v_snapshot_respondent_record.employer_address_line_4::TEXT, v_current_respondent_record.employer_address_line_4::TEXT),
                          ('Employer address line 5', NULL, TRUE, v_snapshot_respondent_record.employer_address_line_5::TEXT, v_current_respondent_record.employer_address_line_5::TEXT),
                          ('Employer postcode', NULL, TRUE, v_snapshot_respondent_record.employer_postcode::TEXT, v_current_respondent_record.employer_postcode::TEXT),
                          ('Employer country', 'country', TRUE, v_snapshot_respondent_record.employer_country_id::TEXT, v_current_respondent_record.employer_country_id::TEXT),
                          ('Third-party name or organisation name', NULL, TRUE, v_snapshot_respondent_record.third_party_name_organisation::TEXT, v_current_respondent_record.third_party_name_organisation::TEXT),
                          ('Relationship to respondent or applicant', NULL, TRUE, v_snapshot_respondent_record.third_party_relationship::TEXT, v_current_respondent_record.third_party_relationship::TEXT),
                          ('Third-party reference', NULL, TRUE, v_snapshot_respondent_record.third_party_reference::TEXT, v_current_respondent_record.third_party_reference::TEXT),
                          ('Third-party address line 1', NULL, TRUE, v_snapshot_respondent_record.third_party_address_line_1::TEXT, v_current_respondent_record.third_party_address_line_1::TEXT),
                          ('Third-party address line 2', NULL, TRUE, v_snapshot_respondent_record.third_party_address_line_2::TEXT, v_current_respondent_record.third_party_address_line_2::TEXT),
                          ('Third-party address line 3', NULL, TRUE, v_snapshot_respondent_record.third_party_address_line_3::TEXT, v_current_respondent_record.third_party_address_line_3::TEXT),
                          ('Third-party address line 4', NULL, TRUE, v_snapshot_respondent_record.third_party_address_line_4::TEXT, v_current_respondent_record.third_party_address_line_4::TEXT),
                          ('Third-party address line 5', NULL, TRUE, v_snapshot_respondent_record.third_party_address_line_5::TEXT, v_current_respondent_record.third_party_address_line_5::TEXT),
                          ('Third-party postcode', NULL, TRUE, v_snapshot_respondent_record.third_party_postcode::TEXT, v_current_respondent_record.third_party_postcode::TEXT),
                          ('Third-party country', 'country', TRUE, v_snapshot_respondent_record.third_party_country::TEXT, v_current_respondent_record.third_party_country::TEXT),
                          ('Case type', NULL, TRUE, v_snapshot_respondent_record.casefile_type::TEXT, v_current_respondent_record.casefile_type::TEXT),
                          ('Account comment', NULL, TRUE, v_snapshot_respondent_record.account_comment::TEXT, v_current_respondent_record.account_comment::TEXT),
                          ('REMO reference', NULL, TRUE, v_snapshot_respondent_record.remo_reference::TEXT, v_current_respondent_record.remo_reference::TEXT),
                          ('Central authority reference', NULL, TRUE, v_snapshot_respondent_record.ca_reference::TEXT, v_current_respondent_record.ca_reference::TEXT),
                          ('Central authority selection', 'authority', TRUE, v_snapshot_respondent_record.central_authority_id::TEXT, v_current_respondent_record.central_authority_id::TEXT)
                   ) auditable_data_items(
                                          item,
                                          reference_type,
                                          applies,
                                          before_text,
                                          after_text
                                         )
             WHERE auditable_data_items.applies
               AND NULLIF(auditable_data_items.before_text, '')
                   IS DISTINCT FROM NULLIF(auditable_data_items.after_text, '')
             ORDER BY auditable_data_items.item COLLATE "C";

    ELSE

        -- Creditor accounts, including Applicants
        OPEN v_changed_items FOR
            SELECT
                   auditable_data_items.item,
                   auditable_data_items.reference_type,
                   NULLIF(auditable_data_items.before_text, '') AS prior_value,
                   NULLIF(auditable_data_items.after_text, '')  AS saved_value
              FROM (
                    VALUES
                          ('Name', NULL, TRUE,
                              COALESCE(
                                  NULLIF(BTRIM(v_snapshot_creditor_record.party_organisation_name), ''),
                                  CONCAT_WS(' ',
                                      NULLIF(BTRIM(v_snapshot_creditor_record.party_title), ''),
                                      NULLIF(BTRIM(v_snapshot_creditor_record.party_forenames), ''),
                                      NULLIF(BTRIM(v_snapshot_creditor_record.party_surname), ''))),
                              COALESCE(
                                  NULLIF(BTRIM(v_current_creditor_record.party_organisation_name), ''),
                                  CONCAT_WS(' ',
                                      NULLIF(BTRIM(v_current_creditor_record.party_title), ''),
                                      NULLIF(BTRIM(v_current_creditor_record.party_forenames), ''),
                                      NULLIF(BTRIM(v_current_creditor_record.party_surname), '')))),
                          ('Date of birth', NULL, v_applicant AND NOT v_organisation, TO_CHAR(v_snapshot_creditor_record.party_birth_date, 'YYYY-MM-DD'), TO_CHAR(v_current_creditor_record.party_birth_date, 'YYYY-MM-DD')),
                          ('Restrict personal information', NULL, v_applicant AND NOT v_organisation,
                              CASE v_snapshot_creditor_record.party_restrict_personal_information
                                  WHEN TRUE THEN 'Yes'
                                  WHEN FALSE THEN 'No'
                              END,
                              CASE v_current_creditor_record.party_restrict_personal_information
                                  WHEN TRUE THEN 'Yes'
                                  WHEN FALSE THEN 'No'
                              END),
                          ('Address line 1', NULL, TRUE, v_snapshot_creditor_record.party_address_line_1::TEXT, v_current_creditor_record.party_address_line_1::TEXT),
                          ('Address line 2', NULL, TRUE, v_snapshot_creditor_record.party_address_line_2::TEXT, v_current_creditor_record.party_address_line_2::TEXT),
                          ('Address line 3', NULL, TRUE, v_snapshot_creditor_record.party_address_line_3::TEXT, v_current_creditor_record.party_address_line_3::TEXT),
                          ('Address line 4', NULL, TRUE, v_snapshot_creditor_record.party_address_line_4::TEXT, v_current_creditor_record.party_address_line_4::TEXT),
                          ('Address line 5', NULL, TRUE, v_snapshot_creditor_record.party_address_line_5::TEXT, v_current_creditor_record.party_address_line_5::TEXT),
                          ('Postcode', NULL, TRUE, v_snapshot_creditor_record.party_postcode::TEXT, v_current_creditor_record.party_postcode::TEXT),
                          ('Country', 'country', TRUE, v_snapshot_creditor_record.party_country_id::TEXT, v_current_creditor_record.party_country_id::TEXT),
                          ('Main email address', NULL, v_applicant, v_snapshot_creditor_record.party_email_1::TEXT, v_current_creditor_record.party_email_1::TEXT),
                          ('Other email address', NULL, v_applicant, v_snapshot_creditor_record.party_email_2::TEXT, v_current_creditor_record.party_email_2::TEXT),
                          ('Main telephone number', NULL, v_applicant, v_snapshot_creditor_record.party_main_telephone_number::TEXT, v_current_creditor_record.party_main_telephone_number::TEXT),
                          ('Other telephone number', NULL, v_applicant, v_snapshot_creditor_record.party_other_telephone_number::TEXT, v_current_creditor_record.party_other_telephone_number::TEXT),

                          ('Alias Name 1', NULL, v_applicant AND NOT v_organisation,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_creditor_record.alias_1_forenames), ''), NULLIF(BTRIM(v_snapshot_creditor_record.alias_1_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_creditor_record.alias_1_forenames), ''), NULLIF(BTRIM(v_current_creditor_record.alias_1_surname), ''))),
                          ('Alias Name 2', NULL, v_applicant AND NOT v_organisation,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_creditor_record.alias_2_forenames), ''), NULLIF(BTRIM(v_snapshot_creditor_record.alias_2_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_creditor_record.alias_2_forenames), ''), NULLIF(BTRIM(v_current_creditor_record.alias_2_surname), ''))),
                          ('Alias Name 3', NULL, v_applicant AND NOT v_organisation,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_creditor_record.alias_3_forenames), ''), NULLIF(BTRIM(v_snapshot_creditor_record.alias_3_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_creditor_record.alias_3_forenames), ''), NULLIF(BTRIM(v_current_creditor_record.alias_3_surname), ''))),
                          ('Alias Name 4', NULL, v_applicant AND NOT v_organisation,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_creditor_record.alias_4_forenames), ''), NULLIF(BTRIM(v_snapshot_creditor_record.alias_4_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_creditor_record.alias_4_forenames), ''), NULLIF(BTRIM(v_current_creditor_record.alias_4_surname), ''))),
                          ('Alias Name 5', NULL, v_applicant AND NOT v_organisation,
                              CONCAT_WS(' ', NULLIF(BTRIM(v_snapshot_creditor_record.alias_5_forenames), ''), NULLIF(BTRIM(v_snapshot_creditor_record.alias_5_surname), '')),
                              CONCAT_WS(' ', NULLIF(BTRIM(v_current_creditor_record.alias_5_forenames), ''), NULLIF(BTRIM(v_current_creditor_record.alias_5_surname), ''))),

                          ('Third-party name or organisation name', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_name_organisation::TEXT, v_current_creditor_record.third_party_name_organisation::TEXT),
                          ('Relationship to respondent or applicant', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_relationship::TEXT, v_current_creditor_record.third_party_relationship::TEXT),
                          ('Third-party reference', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_reference::TEXT, v_current_creditor_record.third_party_reference::TEXT),
                          ('Third-party address line 1', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_address_line_1::TEXT, v_current_creditor_record.third_party_address_line_1::TEXT),
                          ('Third-party address line 2', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_address_line_2::TEXT, v_current_creditor_record.third_party_address_line_2::TEXT),
                          ('Third-party address line 3', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_address_line_3::TEXT, v_current_creditor_record.third_party_address_line_3::TEXT),
                          ('Third-party address line 4', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_address_line_4::TEXT, v_current_creditor_record.third_party_address_line_4::TEXT),
                          ('Third-party address line 5', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_address_line_5::TEXT, v_current_creditor_record.third_party_address_line_5::TEXT),
                          ('Third-party postcode', NULL, v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_postcode::TEXT, v_current_creditor_record.third_party_postcode::TEXT),
                          ('Third-party country', 'country', v_applicant AND NOT v_organisation, v_snapshot_creditor_record.third_party_country::TEXT, v_current_creditor_record.third_party_country::TEXT),
                          ('Bank account type', NULL, TRUE, v_old_bank_account_type, v_new_bank_account_type),
                          ('UK name on account', NULL, TRUE, v_snapshot_creditor_record.bank_account_name::TEXT, v_current_creditor_record.bank_account_name::TEXT),
                          ('UK sort code', NULL, TRUE, v_snapshot_creditor_record.bank_sort_code::TEXT, v_current_creditor_record.bank_sort_code::TEXT),
                          ('UK account number', NULL, TRUE, v_snapshot_creditor_record.bank_account_number::TEXT, v_current_creditor_record.bank_account_number::TEXT),
                          ('UK payment reference', NULL, TRUE, v_snapshot_creditor_record.bank_account_reference::TEXT, v_current_creditor_record.bank_account_reference::TEXT),
                          ('Non-UK name on account', NULL, TRUE, v_snapshot_creditor_record.non_uk_bank_detail ->> 'account_name', v_current_creditor_record.non_uk_bank_detail ->> 'account_name'),
                          ('Non-UK BIC or SWIFT code', NULL, TRUE, v_snapshot_creditor_record.non_uk_bank_detail ->> 'bic_or_swift_code', v_current_creditor_record.non_uk_bank_detail ->> 'bic_or_swift_code'),
                          ('Non-UK IBAN', NULL, TRUE, v_snapshot_creditor_record.non_uk_bank_detail ->> 'iban', v_current_creditor_record.non_uk_bank_detail ->> 'iban'),
                          ('Non-UK payment reference', NULL, TRUE, v_snapshot_creditor_record.non_uk_bank_detail ->> 'payment_reference', v_current_creditor_record.non_uk_bank_detail ->> 'payment_reference'),
                          ('Non-UK bank name', NULL, TRUE, v_snapshot_creditor_record.non_uk_bank_detail ->> 'bank_name', v_current_creditor_record.non_uk_bank_detail ->> 'bank_name'),
                          ('Non-UK branch or sort code', NULL, TRUE, v_snapshot_creditor_record.non_uk_bank_detail ->> 'branch_code_or_sort_code', v_current_creditor_record.non_uk_bank_detail ->> 'branch_code_or_sort_code'),
                          ('Non-UK account number', NULL, TRUE, v_snapshot_creditor_record.non_uk_bank_detail ->> 'account_number', v_current_creditor_record.non_uk_bank_detail ->> 'account_number'),
                          ('Foreign authority reference', NULL, v_applicant AND v_organisation, v_snapshot_creditor_record.party_foreign_authority_reference::TEXT, v_current_creditor_record.party_foreign_authority_reference::TEXT)
                   ) auditable_data_items(
                                          item,
                                          reference_type,
                                          applies,
                                          before_text,
                                          after_text
                                         )
             WHERE auditable_data_items.applies
               AND NULLIF(auditable_data_items.before_text, '')
                   IS DISTINCT FROM NULLIF(auditable_data_items.after_text, '')
             ORDER BY auditable_data_items.item COLLATE "C";

    END IF;

    -- Record each change for the selected account
    LOOP
        FETCH v_changed_items INTO v_amendments;
        EXIT WHEN NOT FOUND;

        -- Find the field code for the changed item
        BEGIN
            SELECT f.field_code INTO STRICT v_code
              FROM public.amendment_fields f
             WHERE f.data_item = v_amendments.item;
        EXCEPTION
            WHEN NO_DATA_FOUND THEN
                RAISE EXCEPTION USING ERRCODE = 'P2009',
                    MESSAGE = FORMAT('%s: Cannot finalise account amendment audit. No field code was found for the changed item.', c_procedure_name),
                    DETAIL = FORMAT('data_item = %s', v_amendments.item);
        END;

        v_old := v_amendments.prior_value;
        v_new := v_amendments.saved_value;

        -- Look up the old and new country or authority names for the audit history
        IF v_amendments.reference_type IS NOT NULL THEN
            IF v_old IS NOT NULL THEN
                IF v_amendments.reference_type = 'country' THEN
                    SELECT country_name INTO STRICT v_old
                      FROM public.countries
                     WHERE country_id = v_old::BIGINT;
                ELSE
                    SELECT name INTO STRICT v_old
                      FROM public.major_creditors
                     WHERE major_creditor_id = v_old::BIGINT;
                END IF;
            END IF;
            IF v_new IS NOT NULL THEN
                IF v_amendments.reference_type = 'country' THEN
                    SELECT country_name INTO STRICT v_new
                      FROM public.countries
                     WHERE country_id = v_new::BIGINT;
                ELSE
                    SELECT name INTO STRICT v_new
                      FROM public.major_creditors
                     WHERE major_creditor_id = v_new::BIGINT;
                END IF;
            END IF;
        END IF;

        INSERT INTO public.amendments (
            business_unit_id,
            associated_record_type,
            associated_record_id,
            amended_date,
            amended_by,
            field_code,
            old_value,
            new_value,
            function_code
        ) VALUES (
            pi_business_unit_id,
            pi_record_type,
            pi_associated_account_id::TEXT,
            v_utc,
            pi_amended_by,
            v_code,
            v_old,
            v_new,
            pi_function_code
        );
    END LOOP;

    CLOSE v_changed_items;

    -- Remove the snapshot
    IF v_respondent THEN
        DROP TABLE pg_temp.temp_respondent_account_amendment_list;
    ELSE
        DROP TABLE pg_temp.temp_creditor_account_amendment_list;
    END IF;
EXCEPTION
    WHEN SQLSTATE 'P2001' OR SQLSTATE 'P2002' OR SQLSTATE 'P2003' OR SQLSTATE 'P2004'
      OR SQLSTATE 'P2005' OR SQLSTATE 'P2006'
      OR SQLSTATE 'P2007' OR SQLSTATE 'P2008' OR SQLSTATE 'P2009' THEN
        RAISE NOTICE 'SQLSTATE % - %', SQLSTATE, SQLERRM;
        RAISE;
    WHEN OTHERS THEN
        RAISE NOTICE 'Unexpected error in %: SQLSTATE %', c_procedure_name, SQLSTATE;
        RAISE;
END;
$$;

COMMENT ON PROCEDURE public.p_audit_finalise(
    BIGINT, public.t_associated_record_type_enum, SMALLINT, VARCHAR, VARCHAR
) IS 'Compare the current auditable amendment data field values with those in the snapshot, recording each change in the amendments table. Run in the same session and transaction as Initialise';
