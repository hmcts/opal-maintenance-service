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
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.creditor_account_id          IS 'Minor Creditor account identifier.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.party_id                     IS 'Minor Creditor party identifier, null if absent.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.account_number               IS 'Stored Minor Creditor account number.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.version_number               IS 'Stored creditor version, null when unset.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.pay_by_bacs                  IS 'Stored BACS payment flag for the caller.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.organisation                 IS 'Stored organisation indicator, which may be null.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.organisation_name            IS 'Minor Creditor organisation name.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.title                        IS 'Minor Creditor title.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.forenames                    IS 'Minor Creditor forenames.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.surname                      IS 'Minor Creditor surname.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.address_line_1               IS 'Minor Creditor address line 1.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.address_line_2               IS 'Minor Creditor address line 2.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.address_line_3               IS 'Minor Creditor address line 3.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.address_line_4               IS 'Minor Creditor address line 4.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.address_line_5               IS 'Minor Creditor address line 5.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.postcode                     IS 'Optional Minor Creditor postcode.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.country_id                   IS 'Minor Creditor address country identifier.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.respondent_account_id        IS 'Related Respondent account identifier, null without order terms.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.respondent_account_number    IS 'Related Respondent account number.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.respondent_account_party_id  IS 'Respondent association identifier, null if absent.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.respondent_party_id          IS 'Linked Respondent party identifier, null if unresolved.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.respondent_title             IS 'Linked Respondent title.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.respondent_forenames         IS 'Linked Respondent forenames.';
COMMENT ON COLUMN public.v_minor_creditor_accounts_summary.respondent_surname           IS 'Linked Respondent surname.';
