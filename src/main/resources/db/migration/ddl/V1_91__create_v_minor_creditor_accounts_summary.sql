/**
 * OPAL Program
 *
 * MODULE      : V1_91__create_v_minor_creditor_accounts_summary.sql
 *
 * DESCRIPTION : Expose Minor Creditor summaries and optional linked Respondents.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                Ticket        Nature of Change
 * ----------  --------------------  ------------  ----------------------------------------
 * 22/12/2026  Senna Semakula-Buuza  PO-11816      Create the Minor Creditor accounts summary view.
 */

CREATE VIEW public.v_minor_creditor_accounts_summary AS
   SELECT ca.creditor_account_id          AS creditor_account_id,
          p.party_id                      AS party_id,
          ca.account_number               AS account_number,
          ca.version_number               AS version_number,
          ca.pay_by_bacs                  AS pay_by_bacs,
          p.organisation                  AS organisation,
          p.organisation_name             AS organisation_name,
          p.title                         AS title,
          p.forenames                     AS forenames,
          p.surname                       AS surname,
          p.address_line_1                AS address_line_1,
          p.address_line_2                AS address_line_2,
          p.address_line_3                AS address_line_3,
          p.address_line_4                AS address_line_4,
          p.address_line_5                AS address_line_5,
          p.postcode                      AS postcode,
          p.country_id                    AS country_id,
          ra.respondent_account_id        AS respondent_account_id,
          ra.account_number               AS respondent_account_number,
          rap.respondent_account_party_id AS respondent_account_party_id,
          rp.party_id                     AS respondent_party_id,
          rp.title                        AS respondent_title,
          rp.forenames                    AS respondent_forenames,
          rp.surname                      AS respondent_surname
     FROM public.creditor_accounts           ca
LEFT JOIN public.parties                     p
       ON p.party_id = ca.minor_creditor_party_id
LEFT JOIN (
             SELECT DISTINCT ot.creditor_account_id,
                             ot.respondent_account_id
               FROM public.order_terms ot
          )                                  links
       ON links.creditor_account_id = ca.creditor_account_id
LEFT JOIN public.respondent_accounts         ra
       ON ra.respondent_account_id = links.respondent_account_id
LEFT JOIN public.respondent_account_parties  rap
       ON rap.respondent_account_id = ra.respondent_account_id
      AND rap.association_type      = 'Respondent'
LEFT JOIN public.parties                     rp
       ON rp.party_id = rap.associated_account_id
    WHERE ca.creditor_account_type = 'MN';

COMMENT ON VIEW public.v_minor_creditor_accounts_summary IS 'Minor Creditor summary per distinct order-term account pair and Respondent association, retaining missing links.';
