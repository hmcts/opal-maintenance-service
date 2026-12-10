/**
 * OPAL Program
 *
 * MODULE      : V1_70__create_v_search_respondent_accounts.sql
 *
 * DESCRIPTION : Expose published RM Respondent cases and optional Applicant data for Search Cases.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                Ticket        Nature of Change
 * ----------  --------------------  ------------  ----------------------------------------
 * 10/12/2026  Senna Semakula-Buuza   PO-12574      Create the Respondent search view.
 */

CREATE VIEW public.v_search_respondent_accounts AS
SELECT
    ra.respondent_account_id,
    ra.account_number AS respondent_account_number,
    ra.business_unit_id,
    ra.account_status,
    ra.total_arrears,
    rp.forenames AS respondent_forenames,
    rp.surname AS respondent_surname,
    rp.birth_date AS respondent_birth_date,
    rp.postcode AS respondent_postcode,
    ca.creditor_account_id AS applicant_account_id,
    ca.account_number AS applicant_account_number,
    ap.party_id AS applicant_party_id,
    ap.organisation AS applicant_organisation,
    ap.organisation_name AS applicant_organisation_name,
    ap.forenames AS applicant_forenames,
    ap.surname AS applicant_surname,
    ap.birth_date AS applicant_birth_date,
    ap.postcode AS applicant_postcode
FROM public.respondent_accounts AS ra
INNER JOIN public.respondent_account_parties AS rr
    ON rr.respondent_account_id = ra.respondent_account_id
    AND rr.association_type = 'Respondent'
INNER JOIN public.parties AS rp
    ON rp.party_id = rr.associated_account_id
LEFT JOIN public.respondent_account_parties AS ar
    ON ar.respondent_account_id = ra.respondent_account_id
    AND ar.association_type = 'Applicant'
LEFT JOIN public.creditor_accounts AS ca
    ON ca.creditor_account_id = ar.associated_account_id
LEFT JOIN public.parties AS ap
    ON ap.party_id = ca.minor_creditor_party_id;

COMMENT ON VIEW public.v_search_respondent_accounts IS 'Published RM cases keyed by respondent_account_id, with optional Applicant data. One row per case requires one Respondent link from publication and Applicant uniqueness from PO-12604.';
COMMENT ON COLUMN public.v_search_respondent_accounts.respondent_account_id        IS 'Respondent account identifier and published case identity.';
COMMENT ON COLUMN public.v_search_respondent_accounts.respondent_account_number    IS 'Stored Respondent account number used for exact matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.respondent_forenames         IS 'Stored Respondent forenames used for search matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.respondent_surname           IS 'Stored Respondent surname used for search matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.respondent_birth_date        IS 'Stored Respondent date of birth used for search matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.respondent_postcode          IS 'Stored Respondent postcode used for search matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_account_id         IS 'Creditor account identifier resolved from the Applicant association.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_account_number     IS 'Stored Applicant creditor account number used for exact matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_party_id           IS 'Applicant party ID, null when no Applicant is linked or the creditor account has no party reference.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_organisation       IS 'Stored indicator of an organisation Applicant.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_organisation_name  IS 'Stored Applicant organisation name used for search matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_forenames          IS 'Stored Applicant forenames used for search matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_surname            IS 'Stored Applicant surname used for search matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_birth_date         IS 'Stored Applicant date of birth used for search matching.';
COMMENT ON COLUMN public.v_search_respondent_accounts.applicant_postcode           IS 'Stored Applicant postcode used for search matching.';
