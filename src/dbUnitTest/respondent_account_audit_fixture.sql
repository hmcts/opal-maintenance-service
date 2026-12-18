/**
 * OPAL Program
 *
 * MODULE      : respondent_account_audit_fixture.sql
 * DESCRIPTION : Test-only account audit provider; never apply as a Flyway migration.
 *
 * CHANGE HISTORY:
 * Date        Author    Ticket    Nature of Change
 * ----------  --------  --------  ----------------------------------------
 * 30/11/2026  tonymort  PO-11786  Initial provisional audit provider test coverage.
 * 14/12/2026  tonymort  PO-11786  Reuse the migrated amendment-field catalogue table.
 * 14/12/2026  tonymort  PO-11792  Add guarded creditor audit capability without replacing history.
 */
DO $ownership$
DECLARE
    v_version INTEGER;
BEGIN
    IF to_regclass('public.amendment_fields') IS NULL THEN
        RAISE EXCEPTION 'PO-11786 provisional audit installation refused: migrated amendment catalogue is required';
    END IF;
    IF to_regclass('account_details_contract_fixture.audit_provider') IS NOT NULL THEN
        SELECT provider_version INTO v_version FROM account_details_contract_fixture.audit_provider
        WHERE provider_key = 'PO-11786-respondent-audit';
        IF v_version IS NULL OR v_version NOT IN (2, 3)
            OR to_regclass('public.amendments') IS NULL
            OR to_regclass('public.v_audit_respondent_accounts') IS NULL
            OR to_regprocedure('public.p_audit_initialise(bigint,public.t_associated_record_type_enum)') IS NULL
            OR to_regprocedure('public.p_audit_finalise(bigint,public.t_associated_record_type_enum,smallint,character varying,character varying)') IS NULL
            OR (SELECT count(*) FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
                WHERE n.nspname = 'public' AND p.proname IN ('p_audit_initialise', 'p_audit_finalise')) <> 2
            OR (v_version = 3 AND to_regclass('public.v_audit_creditor_accounts') IS NULL)
            OR (v_version = 2 AND to_regclass('public.v_audit_creditor_accounts') IS NOT NULL)
        THEN
            RAISE EXCEPTION 'PO-11786 provisional audit installation refused: incompatible owned provider';
        END IF;
    ELSIF to_regclass('public.amendments') IS NOT NULL
        OR to_regclass('public.amendment_id_seq') IS NOT NULL
        OR to_regclass('public.v_audit_respondent_accounts') IS NOT NULL
        OR to_regclass('public.v_audit_creditor_accounts') IS NOT NULL
        OR EXISTS (
            SELECT 1 FROM pg_proc p JOIN pg_namespace n ON n.oid = p.pronamespace
            WHERE n.nspname = 'public' AND p.proname IN ('p_audit_initialise', 'p_audit_finalise')
        )
    THEN
        RAISE EXCEPTION 'PO-11786 provisional audit installation refused: existing provider objects';
    END IF;
END;
$ownership$;

CREATE SCHEMA IF NOT EXISTS account_details_contract_fixture;
CREATE TABLE IF NOT EXISTS account_details_contract_fixture.audit_provider (
    provider_key TEXT PRIMARY KEY,
    provider_version INTEGER NOT NULL
);
INSERT INTO account_details_contract_fixture.audit_provider VALUES ('PO-11786-respondent-audit', 3)
ON CONFLICT (provider_key) DO UPDATE SET provider_version = EXCLUDED.provider_version;

-- Flyway V1_67 owns amendment_fields; this fixture only supplies its test catalogue rows.
CREATE SEQUENCE IF NOT EXISTS public.amendment_id_seq AS BIGINT START WITH 1 INCREMENT BY 1 NO CYCLE CACHE 1;
CREATE TABLE IF NOT EXISTS public.amendments (
    amendment_id          BIGINT DEFAULT nextval('public.amendment_id_seq'::regclass) NOT NULL,
    business_unit_id      SMALLINT NOT NULL,
    associated_record_type public.t_associated_record_type_enum NOT NULL,
    associated_record_id  VARCHAR(30) NOT NULL,
    amended_date          TIMESTAMP NOT NULL,
    amended_by            VARCHAR(20) NOT NULL,
    amended_by_name       VARCHAR(100),
    field_code            SMALLINT NOT NULL,
    old_value             TEXT,
    new_value             TEXT,
    function_code         VARCHAR(30),
    CONSTRAINT amendments_pk PRIMARY KEY (amendment_id),
    CONSTRAINT amendments_business_unit_id_fk FOREIGN KEY (business_unit_id)
        REFERENCES public.business_units (business_unit_id),
    CONSTRAINT amendments_field_code_fk FOREIGN KEY (field_code)
        REFERENCES public.amendment_fields (field_code)
);
ALTER SEQUENCE public.amendment_id_seq OWNED BY public.amendments.amendment_id;
CREATE INDEX IF NOT EXISTS amendments_business_unit_id_idx ON public.amendments (business_unit_id);
CREATE INDEX IF NOT EXISTS amendments_field_code_idx ON public.amendments (field_code);

-- Only consumed Respondent/Minor Creditor items are supplied, not the DB team's full seed.
INSERT INTO public.amendment_fields (field_code, data_item) VALUES
    (1, 'Name'),
    (2, 'Date of birth'),
    (3, 'National Insurance number'),
    (4, 'Restrict personal information'),
    (5, 'Address line 1'),
    (6, 'Address line 2'),
    (7, 'Address line 3'),
    (8, 'Address line 4'),
    (9, 'Address line 5'),
    (10, 'Postcode'),
    (11, 'Country'),
    (12, 'Main email address'),
    (13, 'Other email address'),
    (14, 'Main telephone number'),
    (15, 'Other telephone number'),
    (16, 'Alias Name 1'),
    (17, 'Alias Name 2'),
    (18, 'Alias Name 3'),
    (19, 'Alias Name 4'),
    (20, 'Alias Name 5'),
    (21, 'Employer name'),
    (22, 'Employee or employer reference'),
    (23, 'Employer email address'),
    (24, 'Employer telephone number'),
    (25, 'Employer address line 1'),
    (26, 'Employer address line 2'),
    (27, 'Employer address line 3'),
    (28, 'Employer address line 4'),
    (29, 'Employer address line 5'),
    (30, 'Employer postcode'),
    (31, 'Employer country'),
    (32, 'Third-party name or organisation name'),
    (33, 'Relationship to respondent or applicant'),
    (34, 'Third-party reference'),
    (35, 'Third-party address line 1'),
    (36, 'Third-party address line 2'),
    (37, 'Third-party address line 3'),
    (38, 'Third-party address line 4'),
    (39, 'Third-party address line 5'),
    (40, 'Third-party postcode'),
    (41, 'Third-party country'),
    (42, 'Bank account type'),
    (43, 'UK name on account'),
    (44, 'UK sort code'),
    (45, 'UK account number'),
    (46, 'UK payment reference'),
    (47, 'Non-UK name on account'),
    (48, 'Non-UK BIC or SWIFT code'),
    (49, 'Non-UK IBAN'),
    (50, 'Non-UK payment reference'),
    (51, 'Non-UK bank name'),
    (52, 'Non-UK branch or sort code'),
    (53, 'Non-UK account number'),
    (54, 'Case type'),
    (55, 'Account comment'),
    (56, 'REMO reference'),
    (57, 'Central authority reference'),
    (58, 'Central authority selection')
ON CONFLICT (field_code) DO NOTHING;

CREATE OR REPLACE VIEW public.v_audit_respondent_accounts AS
SELECT
    a.respondent_account_id,
    a.casefile_type,
    a.account_comment,
    a.remo_reference,
    a.ca_reference,
    ca.associated_account_id AS central_authority_id,
    p.party_id AS party_party_id,
    p.surname AS party_surname,
    p.forenames AS party_forenames,
    p.title AS party_title,
    p.birth_date AS party_birth_date,
    p.national_insurance_number AS party_national_insurance_number,
    p.address_line_1 AS party_address_line_1,
    p.address_line_2 AS party_address_line_2,
    p.address_line_3 AS party_address_line_3,
    p.address_line_4 AS party_address_line_4,
    p.address_line_5 AS party_address_line_5,
    p.postcode AS party_postcode,
    p.country_id AS party_country_id,
    p.email_1 AS party_email_1,
    p.email_2 AS party_email_2,
    p.restrict_personal_information AS party_restrict_personal_information,
    p.restriction_reason AS party_restriction_reason,
    p.main_telephone_number AS party_main_telephone_number,
    p.other_telephone_number AS party_other_telephone_number,
    al1.alias_id AS alias_1_alias_id,
    al1.forenames AS alias_1_forenames,
    al1.surname AS alias_1_surname,
    al2.alias_id AS alias_2_alias_id,
    al2.forenames AS alias_2_forenames,
    al2.surname AS alias_2_surname,
    al3.alias_id AS alias_3_alias_id,
    al3.forenames AS alias_3_forenames,
    al3.surname AS alias_3_surname,
    al4.alias_id AS alias_4_alias_id,
    al4.forenames AS alias_4_forenames,
    al4.surname AS alias_4_surname,
    al5.alias_id AS alias_5_alias_id,
    al5.forenames AS alias_5_forenames,
    al5.surname AS alias_5_surname,
    d.debtor_detail_id,
    d.employer_name,
    d.employer_address_line_1,
    d.employer_address_line_2,
    d.employer_address_line_3,
    d.employer_address_line_4,
    d.employer_address_line_5,
    d.employer_postcode,
    d.employer_country_id,
    d.employee_reference,
    d.employer_telephone,
    d.employer_email,
    d.other_personal_information,
    t.third_party_contact_id AS third_party_third_party_contact_id,
    t.name_organisation AS third_party_name_organisation,
    t.relationship AS third_party_relationship,
    t.reference AS third_party_reference,
    t.address_line_1 AS third_party_address_line_1,
    t.address_line_2 AS third_party_address_line_2,
    t.address_line_3 AS third_party_address_line_3,
    t.address_line_4 AS third_party_address_line_4,
    t.address_line_5 AS third_party_address_line_5,
    t.postcode AS third_party_postcode,
    t.country AS third_party_country
FROM public.respondent_accounts a
LEFT JOIN public.respondent_account_parties r
    ON r.respondent_account_id = a.respondent_account_id AND r.association_type = 'Respondent'
LEFT JOIN public.parties p ON p.party_id = r.associated_account_id
LEFT JOIN public.debtor_detail d ON d.debtor_detail_id = a.debtor_detail_id
LEFT JOIN public.third_party_contact t ON t.third_party_contact_id = a.third_party_contact_id
LEFT JOIN public.respondent_account_parties ca
    ON ca.respondent_account_id = a.respondent_account_id AND ca.association_type = 'Central Authority'
LEFT JOIN LATERAL (
    SELECT alias_id, forenames, surname
    FROM public.aliases
    WHERE party_id = p.party_id AND sequence_number = 1
    ORDER BY alias_id
    LIMIT 1
) al1 ON true
LEFT JOIN LATERAL (
    SELECT alias_id, forenames, surname
    FROM public.aliases
    WHERE party_id = p.party_id AND sequence_number = 2
    ORDER BY alias_id
    LIMIT 1
) al2 ON true
LEFT JOIN LATERAL (
    SELECT alias_id, forenames, surname
    FROM public.aliases
    WHERE party_id = p.party_id AND sequence_number = 3
    ORDER BY alias_id
    LIMIT 1
) al3 ON true
LEFT JOIN LATERAL (
    SELECT alias_id, forenames, surname
    FROM public.aliases
    WHERE party_id = p.party_id AND sequence_number = 4
    ORDER BY alias_id
    LIMIT 1
) al4 ON true
LEFT JOIN LATERAL (
    SELECT alias_id, forenames, surname
    FROM public.aliases
    WHERE party_id = p.party_id AND sequence_number = 5
    ORDER BY alias_id
    LIMIT 1
) al5 ON true;
COMMENT ON VIEW public.v_audit_respondent_accounts IS
    'PO-11786 provisional Respondent audit projection; replace only through actual provider delivery.';

CREATE OR REPLACE VIEW public.v_audit_creditor_accounts AS
SELECT
    a.creditor_account_id,
    a.business_unit_id,
    p.party_id AS party_party_id,
    p.organisation AS party_organisation,
    p.organisation_name AS party_organisation_name,
    p.title AS party_title,
    p.forenames AS party_forenames,
    p.surname AS party_surname,
    CASE WHEN p.organisation IS TRUE THEN NULLIF(btrim(p.organisation_name), '')
        ELSE NULLIF(regexp_replace(btrim(concat_ws(' ', p.title, p.forenames, p.surname)), '\s+', ' ', 'g'), '')
        END AS party_name,
    p.address_line_1 AS party_address_line_1,
    p.address_line_2 AS party_address_line_2,
    p.address_line_3 AS party_address_line_3,
    p.address_line_4 AS party_address_line_4,
    p.address_line_5 AS party_address_line_5,
    p.postcode AS party_postcode,
    p.country_id AS party_country_id,
    a.bank_account_name,
    a.bank_sort_code,
    a.bank_account_number,
    a.bank_account_reference,
    a.non_uk_bank_detail,
    CASE
        WHEN a.non_uk_bank_detail IS NOT NULL AND a.non_uk_bank_detail::jsonb NOT IN ('null'::jsonb, '{}'::jsonb)
            THEN 'Non-UK Bank'
        WHEN COALESCE(NULLIF(a.bank_account_name, ''), NULLIF(a.bank_sort_code, ''),
            NULLIF(a.bank_account_number, ''), NULLIF(a.bank_account_reference, '')) IS NOT NULL THEN 'UK Bank'
        ELSE 'None or not applicable'
    END AS bank_account_type
FROM public.creditor_accounts a
LEFT JOIN public.parties p ON p.party_id = a.minor_creditor_party_id
WHERE a.creditor_account_type = 'MN';
COMMENT ON VIEW public.v_audit_creditor_accounts IS
    'PO-11792 provisional Minor Creditor audit projection; not full Applicant delivery.';

/**
 * OPAL Program
 * MODULE      : public.p_audit_initialise
 * DESCRIPTION : Capture one Respondent audit before-image in the caller session.
 * PARAMETERS  : IN pi_associated_account_id BIGINT - existing Respondent account.
 *               IN pi_record_type public.t_associated_record_type_enum - respondent_accounts only.
 * CHANGE HISTORY:
 * Date        Author    Ticket    Nature of Change
 * ----------  --------  --------  ----------------------------------------
 * 30/11/2026  tonymort  PO-11786  Initial provisional routine.
 */
CREATE OR REPLACE PROCEDURE public.p_audit_initialise(
    IN pi_associated_account_id BIGINT,
    IN pi_record_type public.t_associated_record_type_enum
)
LANGUAGE plpgsql
AS $initialise$
BEGIN
    IF pi_record_type = 'creditor_accounts' THEN
        IF pi_associated_account_id IS NULL OR (SELECT count(*) FROM public.v_audit_creditor_accounts
            WHERE creditor_account_id = pi_associated_account_id) <> 1 THEN
            RAISE EXCEPTION 'p_audit_initialise: creditor account missing or ambiguous';
        END IF;
        DROP TABLE IF EXISTS pg_temp.temp_creditor_account_amendment_list;
        CREATE TEMPORARY TABLE temp_creditor_account_amendment_list ON COMMIT DROP AS
            SELECT * FROM public.v_audit_creditor_accounts WHERE creditor_account_id = pi_associated_account_id;
        RETURN;
    END IF;
    IF pi_associated_account_id IS NULL OR pi_record_type IS DISTINCT FROM 'respondent_accounts' THEN
        RAISE EXCEPTION 'p_audit_initialise: invalid account or record type';
    END IF;
    IF (SELECT count(*) FROM public.v_audit_respondent_accounts
        WHERE respondent_account_id = pi_associated_account_id) <> 1 THEN
        RAISE EXCEPTION 'p_audit_initialise: account missing or ambiguous';
    END IF;

    DROP TABLE IF EXISTS pg_temp.temp_respondent_account_amendment_list;
    CREATE TEMPORARY TABLE temp_respondent_account_amendment_list ON COMMIT DROP AS
        SELECT * FROM public.v_audit_respondent_accounts
        WHERE respondent_account_id = pi_associated_account_id;

EXCEPTION
    WHEN OTHERS THEN
        RAISE;
END;
$initialise$;

/**
 * OPAL Program
 * MODULE      : public.p_audit_finalise
 * DESCRIPTION : Record changed Respondent business items in the caller transaction.
 * PARAMETERS  : IN pi_associated_account_id BIGINT - captured Respondent account.
 *               IN pi_record_type public.t_associated_record_type_enum - respondent_accounts only.
 *               IN pi_business_unit_id SMALLINT - stored owning Business Unit.
 *               IN pi_amended_by VARCHAR(20) - authenticated Business Unit User ID.
 *               IN pi_function_code VARCHAR(30) - ACCOUNT_DETAILS.
 * CHANGE HISTORY:
 * Date        Author    Ticket    Nature of Change
 * ----------  --------  --------  ----------------------------------------
 * 30/11/2026  tonymort  PO-11786  Initial provisional routine.
 */
CREATE OR REPLACE PROCEDURE public.p_audit_finalise(
    IN pi_associated_account_id BIGINT,
    IN pi_record_type public.t_associated_record_type_enum,
    IN pi_business_unit_id SMALLINT,
    IN pi_amended_by VARCHAR(20),
    IN pi_function_code VARCHAR(30)
)
LANGUAGE plpgsql
AS $finalise$
DECLARE
    v_before public.v_audit_respondent_accounts%ROWTYPE;
    v_after public.v_audit_respondent_accounts%ROWTYPE;
    v_change RECORD;
    v_before_creditor public.v_audit_creditor_accounts%ROWTYPE;
    v_after_creditor public.v_audit_creditor_accounts%ROWTYPE;
BEGIN
    IF pi_record_type = 'creditor_accounts' THEN
        IF pi_associated_account_id IS NULL OR pi_business_unit_id IS NULL
            OR pi_amended_by IS NULL OR btrim(pi_amended_by) = '' OR length(pi_amended_by) > 20
            OR pi_function_code IS DISTINCT FROM 'ACCOUNT_DETAILS' THEN
            RAISE EXCEPTION 'p_audit_finalise: invalid required creditor metadata';
        END IF;
        IF NOT EXISTS (SELECT 1 FROM public.creditor_accounts WHERE creditor_account_id = pi_associated_account_id
            AND business_unit_id = pi_business_unit_id AND creditor_account_type = 'MN') THEN
            RAISE EXCEPTION 'p_audit_finalise: creditor account or stored Business Unit mismatch';
        END IF;
        IF to_regclass('pg_temp.temp_creditor_account_amendment_list') IS NULL THEN
            RAISE EXCEPTION 'p_audit_finalise: creditor before-image missing';
        END IF;
        SELECT * INTO STRICT v_before_creditor FROM pg_temp.temp_creditor_account_amendment_list;
        IF v_before_creditor.creditor_account_id IS DISTINCT FROM pi_associated_account_id THEN
            RAISE EXCEPTION 'p_audit_finalise: creditor before-image account mismatch';
        END IF;
        SELECT * INTO STRICT v_after_creditor FROM public.v_audit_creditor_accounts
        WHERE creditor_account_id = pi_associated_account_id;
        FOR v_change IN
            SELECT * FROM (VALUES
                (1, 'Name',
                    NULLIF(v_before_creditor.party_name::text, ''), NULLIF(v_after_creditor.party_name::text, ''),
                    NULLIF(v_before_creditor.party_name::text, ''), NULLIF(v_after_creditor.party_name::text, '')),
                (5, 'Address line 1',
                    NULLIF(v_before_creditor.party_address_line_1::text, ''), NULLIF(v_after_creditor.party_address_line_1::text, ''),
                    NULLIF(v_before_creditor.party_address_line_1::text, ''), NULLIF(v_after_creditor.party_address_line_1::text, '')),
                (6, 'Address line 2',
                    NULLIF(v_before_creditor.party_address_line_2::text, ''), NULLIF(v_after_creditor.party_address_line_2::text, ''),
                    NULLIF(v_before_creditor.party_address_line_2::text, ''), NULLIF(v_after_creditor.party_address_line_2::text, '')),
                (7, 'Address line 3',
                    NULLIF(v_before_creditor.party_address_line_3::text, ''), NULLIF(v_after_creditor.party_address_line_3::text, ''),
                    NULLIF(v_before_creditor.party_address_line_3::text, ''), NULLIF(v_after_creditor.party_address_line_3::text, '')),
                (8, 'Address line 4',
                    NULLIF(v_before_creditor.party_address_line_4::text, ''), NULLIF(v_after_creditor.party_address_line_4::text, ''),
                    NULLIF(v_before_creditor.party_address_line_4::text, ''), NULLIF(v_after_creditor.party_address_line_4::text, '')),
                (9, 'Address line 5',
                    NULLIF(v_before_creditor.party_address_line_5::text, ''), NULLIF(v_after_creditor.party_address_line_5::text, ''),
                    NULLIF(v_before_creditor.party_address_line_5::text, ''), NULLIF(v_after_creditor.party_address_line_5::text, '')),
                (10, 'Postcode',
                    NULLIF(v_before_creditor.party_postcode::text, ''), NULLIF(v_after_creditor.party_postcode::text, ''),
                    NULLIF(v_before_creditor.party_postcode::text, ''), NULLIF(v_after_creditor.party_postcode::text, '')),
                (11, 'Country',
                    NULLIF(v_before_creditor.party_country_id::text, ''), NULLIF(v_after_creditor.party_country_id::text, ''),
                    (SELECT country_name FROM public.countries WHERE country_id = v_before_creditor.party_country_id), (SELECT country_name FROM public.countries WHERE country_id = v_after_creditor.party_country_id)),
                (42, 'Bank account type',
                    NULLIF(v_before_creditor.bank_account_type::text, ''), NULLIF(v_after_creditor.bank_account_type::text, ''),
                    NULLIF(v_before_creditor.bank_account_type::text, ''), NULLIF(v_after_creditor.bank_account_type::text, '')),
                (43, 'UK name on account',
                    NULLIF(v_before_creditor.bank_account_name::text, ''), NULLIF(v_after_creditor.bank_account_name::text, ''),
                    NULLIF(v_before_creditor.bank_account_name::text, ''), NULLIF(v_after_creditor.bank_account_name::text, '')),
                (44, 'UK sort code',
                    NULLIF(v_before_creditor.bank_sort_code::text, ''), NULLIF(v_after_creditor.bank_sort_code::text, ''),
                    NULLIF(v_before_creditor.bank_sort_code::text, ''), NULLIF(v_after_creditor.bank_sort_code::text, '')),
                (45, 'UK account number',
                    NULLIF(v_before_creditor.bank_account_number::text, ''), NULLIF(v_after_creditor.bank_account_number::text, ''),
                    NULLIF(v_before_creditor.bank_account_number::text, ''), NULLIF(v_after_creditor.bank_account_number::text, '')),
                (46, 'UK payment reference',
                    NULLIF(v_before_creditor.bank_account_reference::text, ''), NULLIF(v_after_creditor.bank_account_reference::text, ''),
                    NULLIF(v_before_creditor.bank_account_reference::text, ''), NULLIF(v_after_creditor.bank_account_reference::text, '')),
                (47, 'Non-UK name on account',
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'account_name', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'account_name', ''),
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'account_name', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'account_name', '')),
                (48, 'Non-UK BIC or SWIFT code',
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'bic_or_swift_code', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'bic_or_swift_code', ''),
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'bic_or_swift_code', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'bic_or_swift_code', '')),
                (49, 'Non-UK IBAN',
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'iban', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'iban', ''),
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'iban', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'iban', '')),
                (50, 'Non-UK payment reference',
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'payment_reference', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'payment_reference', ''),
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'payment_reference', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'payment_reference', '')),
                (51, 'Non-UK bank name',
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'bank_name', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'bank_name', ''),
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'bank_name', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'bank_name', '')),
                (52, 'Non-UK branch or sort code',
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'branch_code_or_sort_code', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'branch_code_or_sort_code', ''),
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'branch_code_or_sort_code', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'branch_code_or_sort_code', '')),
                (53, 'Non-UK account number',
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'account_number', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'account_number', ''),
                    NULLIF(v_before_creditor.non_uk_bank_detail::jsonb->>'account_number', ''), NULLIF(v_after_creditor.non_uk_bank_detail::jsonb->>'account_number', ''))
            ) AS item(field_code, data_item, old_key, new_key, old_value, new_value)
            WHERE old_key IS DISTINCT FROM new_key
        LOOP
            IF (SELECT count(*) FROM public.amendment_fields WHERE data_item = v_change.data_item) <> 1
                OR NOT EXISTS (SELECT 1 FROM public.amendment_fields
                    WHERE field_code = v_change.field_code AND data_item = v_change.data_item) THEN
                RAISE EXCEPTION 'p_audit_finalise: required creditor amendment mapping missing or ambiguous';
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
                pi_associated_account_id::text,
                clock_timestamp() AT TIME ZONE 'UTC',
                pi_amended_by,
                v_change.field_code,
                v_change.old_value,
                v_change.new_value,
                pi_function_code
            );
        END LOOP;
        DROP TABLE pg_temp.temp_creditor_account_amendment_list;
        RETURN;
    END IF;
    IF pi_associated_account_id IS NULL OR pi_record_type IS DISTINCT FROM 'respondent_accounts'
        OR pi_business_unit_id IS NULL OR pi_amended_by IS NULL OR btrim(pi_amended_by) = ''
        OR length(pi_amended_by) > 20 OR pi_function_code IS DISTINCT FROM 'ACCOUNT_DETAILS' THEN
        RAISE EXCEPTION 'p_audit_finalise: invalid required metadata';
    END IF;
    IF NOT EXISTS (SELECT 1 FROM public.respondent_accounts
        WHERE respondent_account_id = pi_associated_account_id AND business_unit_id = pi_business_unit_id) THEN
        RAISE EXCEPTION 'p_audit_finalise: account or stored Business Unit mismatch';
    END IF;
    IF to_regclass('pg_temp.temp_respondent_account_amendment_list') IS NULL THEN
        RAISE EXCEPTION 'p_audit_finalise: before-image missing';
    END IF;

    SELECT * INTO STRICT v_before FROM pg_temp.temp_respondent_account_amendment_list;
    IF v_before.respondent_account_id IS DISTINCT FROM pi_associated_account_id THEN
        RAISE EXCEPTION 'p_audit_finalise: before-image account mismatch';
    END IF;
    SELECT * INTO STRICT v_after FROM public.v_audit_respondent_accounts
    WHERE respondent_account_id = pi_associated_account_id;

    FOR v_change IN
        SELECT * FROM (VALUES
            (1, 'Name', NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.party_title, v_before.party_forenames, v_before.party_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.party_title, v_after.party_forenames, v_after.party_surname)), '\s+', ' ', 'g'), ''),
                NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.party_title, v_before.party_forenames, v_before.party_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.party_title, v_after.party_forenames, v_after.party_surname)), '\s+', ' ', 'g'), '')),
            (2, 'Date of birth', to_char(v_before.party_birth_date, 'YYYY-MM-DD'), to_char(v_after.party_birth_date, 'YYYY-MM-DD'),
                to_char(v_before.party_birth_date, 'YYYY-MM-DD'), to_char(v_after.party_birth_date, 'YYYY-MM-DD')),
            (3, 'National Insurance number', NULLIF(v_before.party_national_insurance_number::text, ''), NULLIF(v_after.party_national_insurance_number::text, ''),
                NULLIF(v_before.party_national_insurance_number::text, ''), NULLIF(v_after.party_national_insurance_number::text, '')),
            (4, 'Restrict personal information', CASE v_before.party_restrict_personal_information WHEN true THEN 'Yes' WHEN false THEN 'No' END, CASE v_after.party_restrict_personal_information WHEN true THEN 'Yes' WHEN false THEN 'No' END,
                CASE v_before.party_restrict_personal_information WHEN true THEN 'Yes' WHEN false THEN 'No' END, CASE v_after.party_restrict_personal_information WHEN true THEN 'Yes' WHEN false THEN 'No' END),
            (5, 'Address line 1', NULLIF(v_before.party_address_line_1::text, ''), NULLIF(v_after.party_address_line_1::text, ''),
                NULLIF(v_before.party_address_line_1::text, ''), NULLIF(v_after.party_address_line_1::text, '')),
            (6, 'Address line 2', NULLIF(v_before.party_address_line_2::text, ''), NULLIF(v_after.party_address_line_2::text, ''),
                NULLIF(v_before.party_address_line_2::text, ''), NULLIF(v_after.party_address_line_2::text, '')),
            (7, 'Address line 3', NULLIF(v_before.party_address_line_3::text, ''), NULLIF(v_after.party_address_line_3::text, ''),
                NULLIF(v_before.party_address_line_3::text, ''), NULLIF(v_after.party_address_line_3::text, '')),
            (8, 'Address line 4', NULLIF(v_before.party_address_line_4::text, ''), NULLIF(v_after.party_address_line_4::text, ''),
                NULLIF(v_before.party_address_line_4::text, ''), NULLIF(v_after.party_address_line_4::text, '')),
            (9, 'Address line 5', NULLIF(v_before.party_address_line_5::text, ''), NULLIF(v_after.party_address_line_5::text, ''),
                NULLIF(v_before.party_address_line_5::text, ''), NULLIF(v_after.party_address_line_5::text, '')),
            (10, 'Postcode', NULLIF(v_before.party_postcode::text, ''), NULLIF(v_after.party_postcode::text, ''),
                NULLIF(v_before.party_postcode::text, ''), NULLIF(v_after.party_postcode::text, '')),
            (11, 'Country', NULLIF(v_before.party_country_id::text, ''), NULLIF(v_after.party_country_id::text, ''),
                (SELECT country_name FROM public.countries WHERE country_id = v_before.party_country_id), (SELECT country_name FROM public.countries WHERE country_id = v_after.party_country_id)),
            (12, 'Main email address', NULLIF(v_before.party_email_1::text, ''), NULLIF(v_after.party_email_1::text, ''),
                NULLIF(v_before.party_email_1::text, ''), NULLIF(v_after.party_email_1::text, '')),
            (13, 'Other email address', NULLIF(v_before.party_email_2::text, ''), NULLIF(v_after.party_email_2::text, ''),
                NULLIF(v_before.party_email_2::text, ''), NULLIF(v_after.party_email_2::text, '')),
            (14, 'Main telephone number', NULLIF(v_before.party_main_telephone_number::text, ''), NULLIF(v_after.party_main_telephone_number::text, ''),
                NULLIF(v_before.party_main_telephone_number::text, ''), NULLIF(v_after.party_main_telephone_number::text, '')),
            (15, 'Other telephone number', NULLIF(v_before.party_other_telephone_number::text, ''), NULLIF(v_after.party_other_telephone_number::text, ''),
                NULLIF(v_before.party_other_telephone_number::text, ''), NULLIF(v_after.party_other_telephone_number::text, '')),
            (16, 'Alias Name 1', NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_1_forenames, v_before.alias_1_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_1_forenames, v_after.alias_1_surname)), '\s+', ' ', 'g'), ''),
                NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_1_forenames, v_before.alias_1_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_1_forenames, v_after.alias_1_surname)), '\s+', ' ', 'g'), '')),
            (17, 'Alias Name 2', NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_2_forenames, v_before.alias_2_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_2_forenames, v_after.alias_2_surname)), '\s+', ' ', 'g'), ''),
                NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_2_forenames, v_before.alias_2_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_2_forenames, v_after.alias_2_surname)), '\s+', ' ', 'g'), '')),
            (18, 'Alias Name 3', NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_3_forenames, v_before.alias_3_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_3_forenames, v_after.alias_3_surname)), '\s+', ' ', 'g'), ''),
                NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_3_forenames, v_before.alias_3_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_3_forenames, v_after.alias_3_surname)), '\s+', ' ', 'g'), '')),
            (19, 'Alias Name 4', NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_4_forenames, v_before.alias_4_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_4_forenames, v_after.alias_4_surname)), '\s+', ' ', 'g'), ''),
                NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_4_forenames, v_before.alias_4_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_4_forenames, v_after.alias_4_surname)), '\s+', ' ', 'g'), '')),
            (20, 'Alias Name 5', NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_5_forenames, v_before.alias_5_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_5_forenames, v_after.alias_5_surname)), '\s+', ' ', 'g'), ''),
                NULLIF(regexp_replace(btrim(concat_ws(' ', v_before.alias_5_forenames, v_before.alias_5_surname)), '\s+', ' ', 'g'), ''), NULLIF(regexp_replace(btrim(concat_ws(' ', v_after.alias_5_forenames, v_after.alias_5_surname)), '\s+', ' ', 'g'), '')),
            (21, 'Employer name', NULLIF(v_before.employer_name::text, ''), NULLIF(v_after.employer_name::text, ''),
                NULLIF(v_before.employer_name::text, ''), NULLIF(v_after.employer_name::text, '')),
            (22, 'Employee or employer reference', NULLIF(v_before.employee_reference::text, ''), NULLIF(v_after.employee_reference::text, ''),
                NULLIF(v_before.employee_reference::text, ''), NULLIF(v_after.employee_reference::text, '')),
            (23, 'Employer email address', NULLIF(v_before.employer_email::text, ''), NULLIF(v_after.employer_email::text, ''),
                NULLIF(v_before.employer_email::text, ''), NULLIF(v_after.employer_email::text, '')),
            (24, 'Employer telephone number', NULLIF(v_before.employer_telephone::text, ''), NULLIF(v_after.employer_telephone::text, ''),
                NULLIF(v_before.employer_telephone::text, ''), NULLIF(v_after.employer_telephone::text, '')),
            (25, 'Employer address line 1', NULLIF(v_before.employer_address_line_1::text, ''), NULLIF(v_after.employer_address_line_1::text, ''),
                NULLIF(v_before.employer_address_line_1::text, ''), NULLIF(v_after.employer_address_line_1::text, '')),
            (26, 'Employer address line 2', NULLIF(v_before.employer_address_line_2::text, ''), NULLIF(v_after.employer_address_line_2::text, ''),
                NULLIF(v_before.employer_address_line_2::text, ''), NULLIF(v_after.employer_address_line_2::text, '')),
            (27, 'Employer address line 3', NULLIF(v_before.employer_address_line_3::text, ''), NULLIF(v_after.employer_address_line_3::text, ''),
                NULLIF(v_before.employer_address_line_3::text, ''), NULLIF(v_after.employer_address_line_3::text, '')),
            (28, 'Employer address line 4', NULLIF(v_before.employer_address_line_4::text, ''), NULLIF(v_after.employer_address_line_4::text, ''),
                NULLIF(v_before.employer_address_line_4::text, ''), NULLIF(v_after.employer_address_line_4::text, '')),
            (29, 'Employer address line 5', NULLIF(v_before.employer_address_line_5::text, ''), NULLIF(v_after.employer_address_line_5::text, ''),
                NULLIF(v_before.employer_address_line_5::text, ''), NULLIF(v_after.employer_address_line_5::text, '')),
            (30, 'Employer postcode', NULLIF(v_before.employer_postcode::text, ''), NULLIF(v_after.employer_postcode::text, ''),
                NULLIF(v_before.employer_postcode::text, ''), NULLIF(v_after.employer_postcode::text, '')),
            (31, 'Employer country', NULLIF(v_before.employer_country_id::text, ''), NULLIF(v_after.employer_country_id::text, ''),
                (SELECT country_name FROM public.countries WHERE country_id = v_before.employer_country_id), (SELECT country_name FROM public.countries WHERE country_id = v_after.employer_country_id)),
            (32, 'Third-party name or organisation name', NULLIF(v_before.third_party_name_organisation::text, ''), NULLIF(v_after.third_party_name_organisation::text, ''),
                NULLIF(v_before.third_party_name_organisation::text, ''), NULLIF(v_after.third_party_name_organisation::text, '')),
            (33, 'Relationship to respondent or applicant', NULLIF(v_before.third_party_relationship::text, ''), NULLIF(v_after.third_party_relationship::text, ''),
                NULLIF(v_before.third_party_relationship::text, ''), NULLIF(v_after.third_party_relationship::text, '')),
            (34, 'Third-party reference', NULLIF(v_before.third_party_reference::text, ''), NULLIF(v_after.third_party_reference::text, ''),
                NULLIF(v_before.third_party_reference::text, ''), NULLIF(v_after.third_party_reference::text, '')),
            (35, 'Third-party address line 1', NULLIF(v_before.third_party_address_line_1::text, ''), NULLIF(v_after.third_party_address_line_1::text, ''),
                NULLIF(v_before.third_party_address_line_1::text, ''), NULLIF(v_after.third_party_address_line_1::text, '')),
            (36, 'Third-party address line 2', NULLIF(v_before.third_party_address_line_2::text, ''), NULLIF(v_after.third_party_address_line_2::text, ''),
                NULLIF(v_before.third_party_address_line_2::text, ''), NULLIF(v_after.third_party_address_line_2::text, '')),
            (37, 'Third-party address line 3', NULLIF(v_before.third_party_address_line_3::text, ''), NULLIF(v_after.third_party_address_line_3::text, ''),
                NULLIF(v_before.third_party_address_line_3::text, ''), NULLIF(v_after.third_party_address_line_3::text, '')),
            (38, 'Third-party address line 4', NULLIF(v_before.third_party_address_line_4::text, ''), NULLIF(v_after.third_party_address_line_4::text, ''),
                NULLIF(v_before.third_party_address_line_4::text, ''), NULLIF(v_after.third_party_address_line_4::text, '')),
            (39, 'Third-party address line 5', NULLIF(v_before.third_party_address_line_5::text, ''), NULLIF(v_after.third_party_address_line_5::text, ''),
                NULLIF(v_before.third_party_address_line_5::text, ''), NULLIF(v_after.third_party_address_line_5::text, '')),
            (40, 'Third-party postcode', NULLIF(v_before.third_party_postcode::text, ''), NULLIF(v_after.third_party_postcode::text, ''),
                NULLIF(v_before.third_party_postcode::text, ''), NULLIF(v_after.third_party_postcode::text, '')),
            (41, 'Third-party country', NULLIF(v_before.third_party_country::text, ''), NULLIF(v_after.third_party_country::text, ''),
                (SELECT country_name FROM public.countries WHERE country_id = v_before.third_party_country), (SELECT country_name FROM public.countries WHERE country_id = v_after.third_party_country)),
            (54, 'Case type', NULLIF(v_before.casefile_type::text, ''), NULLIF(v_after.casefile_type::text, ''),
                NULLIF(v_before.casefile_type::text, ''), NULLIF(v_after.casefile_type::text, '')),
            (55, 'Account comment', NULLIF(v_before.account_comment::text, ''), NULLIF(v_after.account_comment::text, ''),
                NULLIF(v_before.account_comment::text, ''), NULLIF(v_after.account_comment::text, '')),
            (56, 'REMO reference', NULLIF(v_before.remo_reference::text, ''), NULLIF(v_after.remo_reference::text, ''),
                NULLIF(v_before.remo_reference::text, ''), NULLIF(v_after.remo_reference::text, '')),
            (57, 'Central authority reference', NULLIF(v_before.ca_reference::text, ''), NULLIF(v_after.ca_reference::text, ''),
                NULLIF(v_before.ca_reference::text, ''), NULLIF(v_after.ca_reference::text, '')),
            (58, 'Central authority selection', NULLIF(v_before.central_authority_id::text, ''), NULLIF(v_after.central_authority_id::text, ''),
                (SELECT name FROM public.major_creditors WHERE major_creditor_id = v_before.central_authority_id), (SELECT name FROM public.major_creditors WHERE major_creditor_id = v_after.central_authority_id))
        ) AS item(field_code, data_item, old_key, new_key, old_value, new_value)
        -- Match full-form optional blank/null equivalence without trimming populated text.
        -- Root-only fields retain their separately owned comparison contract.
        WHERE CASE WHEN field_code <= 41 AND old_key ~ '^[[:space:]]*$' THEN NULL ELSE old_key END
            IS DISTINCT FROM
              CASE WHEN field_code <= 41 AND new_key ~ '^[[:space:]]*$' THEN NULL ELSE new_key END
    LOOP
        IF (SELECT count(*) FROM public.amendment_fields WHERE data_item = v_change.data_item) <> 1
            OR NOT EXISTS (SELECT 1 FROM public.amendment_fields
                WHERE field_code = v_change.field_code AND data_item = v_change.data_item) THEN
            RAISE EXCEPTION 'p_audit_finalise: required amendment mapping missing or ambiguous';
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
            pi_associated_account_id::text,
            clock_timestamp() AT TIME ZONE 'UTC',
            pi_amended_by,
            v_change.field_code,
            CASE WHEN v_change.field_code <= 41 AND v_change.old_value ~ '^[[:space:]]*$'
                THEN NULL ELSE v_change.old_value END,
            CASE WHEN v_change.field_code <= 41 AND v_change.new_value ~ '^[[:space:]]*$'
                THEN NULL ELSE v_change.new_value END,
            pi_function_code
        );
    END LOOP;
    DROP TABLE pg_temp.temp_respondent_account_amendment_list;

EXCEPTION
    WHEN OTHERS THEN
        RAISE;
END;
$finalise$;
