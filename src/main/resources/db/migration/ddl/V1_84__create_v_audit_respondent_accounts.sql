/**
 * OPAL Program
 *
 * MODULE      : V1_84__create_v_audit_respondent_accounts.sql
 *
 * DESCRIPTION : Create the Respondent account audit view.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 16/12/2026  Chris Larkin  PO-11811      Create the Respondent account audit view.
 */

CREATE VIEW public.v_audit_respondent_accounts AS
SELECT
    ra.respondent_account_id,
    ra.casefile_type,
    ra.account_comment,
    ra.remo_reference,
    ra.ca_reference,
    mc.major_creditor_id AS central_authority_id,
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
    p.main_telephone_number AS party_main_telephone_number,
    p.other_telephone_number AS party_other_telephone_number,
    a1.alias_id AS alias_1_alias_id,
    a1.forenames AS alias_1_forenames,
    a1.surname AS alias_1_surname,
    a2.alias_id AS alias_2_alias_id,
    a2.forenames AS alias_2_forenames,
    a2.surname AS alias_2_surname,
    a3.alias_id AS alias_3_alias_id,
    a3.forenames AS alias_3_forenames,
    a3.surname AS alias_3_surname,
    a4.alias_id AS alias_4_alias_id,
    a4.forenames AS alias_4_forenames,
    a4.surname AS alias_4_surname,
    a5.alias_id AS alias_5_alias_id,
    a5.forenames AS alias_5_forenames,
    a5.surname AS alias_5_surname,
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
FROM public.respondent_accounts ra
JOIN public.respondent_account_parties respondent
    ON respondent.respondent_account_id = ra.respondent_account_id
   AND respondent.association_type = 'Respondent'
JOIN public.parties p
    ON p.party_id = respondent.associated_account_id
LEFT JOIN public.respondent_account_parties authority
    ON authority.respondent_account_id = ra.respondent_account_id
   AND authority.association_type = 'Central Authority'
LEFT JOIN public.major_creditors mc
    ON mc.major_creditor_id = authority.associated_account_id
   AND mc.central_authority
LEFT JOIN public.debtor_detail d
    ON d.debtor_detail_id = ra.debtor_detail_id
LEFT JOIN public.third_party_contact t
    ON t.third_party_contact_id = ra.third_party_contact_id
LEFT JOIN public.aliases a1
    ON a1.party_id = p.party_id
   AND a1.sequence_number = 1
LEFT JOIN public.aliases a2
    ON a2.party_id = p.party_id
   AND a2.sequence_number = 2
LEFT JOIN public.aliases a3
    ON a3.party_id = p.party_id
   AND a3.sequence_number = 3
LEFT JOIN public.aliases a4
    ON a4.party_id = p.party_id
   AND a4.sequence_number = 4
LEFT JOIN public.aliases a5
    ON a5.party_id = p.party_id
   AND a5.sequence_number = 5;

COMMENT ON VIEW public.v_audit_respondent_accounts IS
    'Current auditable Respondent account values for amendment initialisation and finalisation.';
