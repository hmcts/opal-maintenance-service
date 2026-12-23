/**
 * OPAL Program
 *
 * MODULE      : V1_90__create_v_respondent_accounts_summary.sql
 * DESCRIPTION : Project Respondent At a Glance details and linked case authorities.
 *
 * CHANGE HISTORY:
 * Date        Author            Ticket        Nature of Change
 * ----------  ----------------  ------------  ----------------------------------------
 * 17/12/2026  Kamil Abdulsalam  PO-11818      Create the Respondent summary view.
 */

CREATE VIEW public.v_respondent_accounts_summary AS
SELECT
    account.respondent_account_id,
    account.version_number,
    account.remo_reference,
    account.ca_reference,
    account.account_comment,
    account.date_arrears_last_updated,
    respondent.party_id AS respondent_party_id,
    respondent.title AS respondent_title,
    respondent.forenames AS respondent_forenames,
    respondent.surname AS respondent_surname,
    respondent.birth_date AS respondent_birth_date,
    respondent.restrict_personal_information AS respondent_restrict_personal_information,
    respondent.address_line_1 AS respondent_address_line_1,
    respondent.address_line_2 AS respondent_address_line_2,
    respondent.address_line_3 AS respondent_address_line_3,
    respondent.address_line_4 AS respondent_address_line_4,
    respondent.address_line_5 AS respondent_address_line_5,
    respondent.postcode AS respondent_postcode,
    respondent.country_id AS respondent_country_id,
    respondent.email_1 AS respondent_email_1,
    creditor.creditor_account_id AS applicant_account_id,
    creditor.account_number AS applicant_account_number,
    applicant.party_id AS applicant_party_id,
    applicant_link.association_type AS applicant_party_type,
    applicant.organisation AS applicant_organisation,
    applicant.title AS applicant_title,
    applicant.forenames AS applicant_forenames,
    applicant.surname AS applicant_surname,
    applicant.restrict_personal_information AS applicant_restrict_personal_information,
    applicant.organisation_name AS applicant_organisation_name,
    authority.major_creditor_id AS central_authority_id,
    authority.name AS central_authority_name
FROM public.respondent_accounts AS account
JOIN public.respondent_account_parties AS respondent_link
    ON respondent_link.respondent_account_id = account.respondent_account_id
    AND respondent_link.association_type = 'Respondent'
JOIN public.parties AS respondent
    ON respondent.party_id = respondent_link.associated_account_id
JOIN public.respondent_account_parties AS applicant_link
    ON applicant_link.respondent_account_id = account.respondent_account_id
    AND applicant_link.association_type = 'Applicant'
JOIN public.creditor_accounts AS creditor
    ON creditor.creditor_account_id = applicant_link.associated_account_id
JOIN public.parties AS applicant
    ON applicant.party_id = creditor.minor_creditor_party_id
LEFT JOIN (
    SELECT link.respondent_account_id, major.major_creditor_id, major.name
    FROM public.respondent_account_parties AS link
    JOIN public.major_creditors AS major ON major.major_creditor_id = link.associated_account_id
    WHERE link.association_type = 'Central Authority' AND major.central_authority IS TRUE
) AS authority ON authority.respondent_account_id = account.respondent_account_id;

COMMENT ON VIEW public.v_respondent_accounts_summary IS
    'Respondent At a Glance with its linked Applicant. One row per qualifying case authority, or one row with null authority details when absent.';
