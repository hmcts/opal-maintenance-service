/**
 * OPAL Program
 *
 * MODULE      : V1_85__create_v_applicant_accounts_summary.sql
 * DESCRIPTION : Expose the Applicant summary and the linked Respondent.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                Ticket        Nature of Change
 * ----------  --------------------  ------------  ----------------------------------------
 * 17/12/2026  Senna Semakula-Buuza  PO-11809      Create the Applicant accounts summary view.
 */

CREATE VIEW public.v_applicant_accounts_summary AS
SELECT
    c.creditor_account_id AS applicant_account_id,
    a.respondent_account_party_id AS applicant_account_party_id,
    p.party_id,
    c.account_number,
    c.version_number,
    c.pay_by_bacs,
    EXISTS (
        SELECT 1
        FROM public.order_terms AS ot
        WHERE ot.respondent_account_id = a.respondent_account_id
          AND ot.creditor_account_id = c.creditor_account_id
    ) AS is_creditor,
    p.organisation,
    p.organisation_name,
    p.title,
    p.forenames,
    p.surname,
    p.birth_date,
    p.restrict_personal_information,
    p.address_line_1,
    p.address_line_2,
    p.address_line_3,
    p.address_line_4,
    p.address_line_5,
    p.postcode,
    p.country_id,
    p.email_1,
    p.email_2,
    p.main_telephone_number,
    p.other_telephone_number,
    t.name_organisation AS third_party_name,
    t.relationship AS third_party_relationship,
    t.reference AS third_party_reference,
    t.address_line_1 AS third_party_address_line_1,
    t.address_line_2 AS third_party_address_line_2,
    t.address_line_3 AS third_party_address_line_3,
    t.address_line_4 AS third_party_address_line_4,
    t.address_line_5 AS third_party_address_line_5,
    t.postcode AS third_party_postcode,
    t.country AS third_party_country_id,
    r.respondent_account_id,
    r.account_number AS respondent_account_number,
    rp.party_id AS respondent_party_id,
    rp.title AS respondent_title,
    rp.forenames AS respondent_forenames,
    rp.surname AS respondent_surname,
    rp.restrict_personal_information AS respondent_restrict_personal_information
FROM public.respondent_account_parties AS a
INNER JOIN public.creditor_accounts AS c
    ON c.creditor_account_id = a.associated_account_id
INNER JOIN public.parties AS p
    ON p.party_id = c.minor_creditor_party_id
INNER JOIN public.respondent_accounts AS r
    ON r.respondent_account_id = a.respondent_account_id
INNER JOIN public.respondent_account_parties AS s
    ON s.respondent_account_id = r.respondent_account_id
    AND s.association_type = 'Respondent'
INNER JOIN public.parties AS rp
    ON rp.party_id = s.associated_account_id
LEFT JOIN public.third_party_contact AS t
    ON t.third_party_contact_id = c.third_party_contact_id
    AND p.organisation IS NOT TRUE
WHERE a.association_type = 'Applicant';

COMMENT ON VIEW public.v_applicant_accounts_summary IS 'One summary per published Applicant association, assuming one Respondent association per case.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.applicant_account_id                     IS 'Creditor account identifier for the Applicant association.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.applicant_account_party_id               IS 'Applicant relationship identifier and summary row identity.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.party_id                                 IS 'Identifier of the Applicant party.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.account_number                           IS 'Stored Applicant creditor account number.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.version_number                           IS 'Stored Applicant creditor account version.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.pay_by_bacs                              IS 'Stored flag for payment by BACS.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.is_creditor                              IS 'Whether an order term matches both the linked Respondent and Applicant creditor accounts.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.organisation                             IS 'Stored organisation flag. Null qualifies as individual for third-party details.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.organisation_name                        IS 'Stored Applicant organisation name.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.title                                    IS 'Stored Applicant title.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.forenames                                IS 'Stored Applicant forenames.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.surname                                  IS 'Stored Applicant surname.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.birth_date                               IS 'Stored Applicant date of birth.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.restrict_personal_information            IS 'Applicant restriction flag.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.address_line_1                           IS 'Applicant address line 1.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.address_line_2                           IS 'Applicant address line 2.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.address_line_3                           IS 'Applicant address line 3.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.address_line_4                           IS 'Applicant address line 4.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.address_line_5                           IS 'Applicant address line 5.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.postcode                                 IS 'Applicant postcode.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.country_id                               IS 'Applicant address country identifier.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.email_1                                  IS 'Primary Applicant email address.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.email_2                                  IS 'Secondary Applicant email address.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.main_telephone_number                    IS 'Main Applicant telephone number.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.other_telephone_number                   IS 'Other Applicant telephone number.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_name                         IS 'Nominated third-party name or organisation for an individual Applicant.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_relationship                 IS 'Nominated third-party relationship.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_reference                    IS 'Nominated third-party reference.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_address_line_1               IS 'Nominated third-party address line 1.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_address_line_2               IS 'Nominated third-party address line 2.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_address_line_3               IS 'Nominated third-party address line 3.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_address_line_4               IS 'Nominated third-party address line 4.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_address_line_5               IS 'Nominated third-party address line 5.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_postcode                     IS 'Nominated third-party postcode.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.third_party_country_id                   IS 'Nominated third-party country identifier.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.respondent_account_id                    IS 'Respondent account identifier for the same case.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.respondent_account_number                IS 'Stored Respondent account number.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.respondent_party_id                      IS 'Identifier of the associated Respondent party.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.respondent_title                         IS 'Stored Respondent title.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.respondent_forenames                     IS 'Stored Respondent forenames.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.respondent_surname                       IS 'Stored Respondent surname.';
COMMENT ON COLUMN public.v_applicant_accounts_summary.respondent_restrict_personal_information IS 'Respondent restriction flag.';
