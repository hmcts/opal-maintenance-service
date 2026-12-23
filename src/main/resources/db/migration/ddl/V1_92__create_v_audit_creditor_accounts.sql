/**
 * OPAL Program
 *
 * MODULE      : V1_92__create_v_audit_creditor_accounts.sql
 *
 * DESCRIPTION : Expose current Applicant and Minor Creditor audit values.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 21/12/2026  Chris Larkin  PO-11810      Create the creditor account audit view.
 */

CREATE VIEW public.v_audit_creditor_accounts AS
   SELECT ca.creditor_account_id,
          ca.bank_sort_code,
          ca.bank_account_number,
          ca.bank_account_name,
          ca.bank_account_reference,
          ca.non_uk_bank_detail,
          p.party_id                         AS party_party_id,
          p.organisation_name                AS party_organisation_name,
          p.foreign_authority_reference      AS party_foreign_authority_reference,
          p.surname                          AS party_surname,
          p.forenames                        AS party_forenames,
          p.title                            AS party_title,
          p.birth_date                       AS party_birth_date,
          p.address_line_1                   AS party_address_line_1,
          p.address_line_2                   AS party_address_line_2,
          p.address_line_3                   AS party_address_line_3,
          p.address_line_4                   AS party_address_line_4,
          p.address_line_5                   AS party_address_line_5,
          p.postcode                         AS party_postcode,
          p.country_id                       AS party_country_id,
          p.email_1                          AS party_email_1,
          p.email_2                          AS party_email_2,
          p.restrict_personal_information    AS party_restrict_personal_information,
          p.main_telephone_number            AS party_main_telephone_number,
          p.other_telephone_number           AS party_other_telephone_number,
          a1.alias_id                        AS alias_1_alias_id,
          a1.forenames                       AS alias_1_forenames,
          a1.surname                         AS alias_1_surname,
          a2.alias_id                        AS alias_2_alias_id,
          a2.forenames                       AS alias_2_forenames,
          a2.surname                         AS alias_2_surname,
          a3.alias_id                        AS alias_3_alias_id,
          a3.forenames                       AS alias_3_forenames,
          a3.surname                         AS alias_3_surname,
          a4.alias_id                        AS alias_4_alias_id,
          a4.forenames                       AS alias_4_forenames,
          a4.surname                         AS alias_4_surname,
          a5.alias_id                        AS alias_5_alias_id,
          a5.forenames                       AS alias_5_forenames,
          a5.surname                         AS alias_5_surname,
          t.third_party_contact_id           AS third_party_third_party_contact_id,
          t.name_organisation                AS third_party_name_organisation,
          t.relationship                     AS third_party_relationship,
          t.reference                        AS third_party_reference,
          t.address_line_1                   AS third_party_address_line_1,
          t.address_line_2                   AS third_party_address_line_2,
          t.address_line_3                   AS third_party_address_line_3,
          t.address_line_4                   AS third_party_address_line_4,
          t.address_line_5                   AS third_party_address_line_5,
          t.postcode                         AS third_party_postcode,
          t.country                          AS third_party_country
     FROM public.creditor_accounts   ca
     JOIN public.parties             p
       ON p.party_id = ca.minor_creditor_party_id
LEFT JOIN public.third_party_contact t
       ON t.third_party_contact_id = ca.third_party_contact_id
LEFT JOIN public.aliases             a1
       ON a1.party_id        = p.party_id
      AND a1.sequence_number = 1
LEFT JOIN public.aliases             a2
       ON a2.party_id        = p.party_id
      AND a2.sequence_number = 2
LEFT JOIN public.aliases             a3
       ON a3.party_id        = p.party_id
      AND a3.sequence_number = 3
LEFT JOIN public.aliases             a4
       ON a4.party_id        = p.party_id
      AND a4.sequence_number = 4
LEFT JOIN public.aliases             a5
       ON a5.party_id        = p.party_id
      AND a5.sequence_number = 5
    WHERE ca.creditor_account_type = 'MN';

COMMENT ON VIEW public.v_audit_creditor_accounts IS
    'Current Applicant and Minor Creditor values for account amendment audit initialisation and finalisation.';
