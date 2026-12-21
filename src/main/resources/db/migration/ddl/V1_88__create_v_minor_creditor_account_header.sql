/**
 * OPAL Program
 *
 * MODULE      : V1_88__create_v_minor_creditor_account_header.sql
 * DESCRIPTION : Expose the RM Minor Creditor header and its current awaiting payout.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                  Ticket      Nature of Change
 * ----------  ----------------------  ----------  ----------------------------------------
 * 21/12/2026  Senna Semakula-Buuza    PO-11815    Create the Minor Creditor account header view.
 */

CREATE VIEW public.v_minor_creditor_account_header AS
   SELECT ca.creditor_account_id,
          ca.account_number,
          ca.business_unit_id,
          bu.business_unit_code,
          bu.business_unit_name,
          ca.version_number,
          p.party_id,
          p.organisation,
          p.title,
          p.forenames,
          p.surname,
          p.organisation_name,
          ca.hold_payout,
          COALESCE((
              SELECT SUM(ct.transaction_amount)
                FROM public.creditor_transactions ct
               WHERE ct.creditor_account_id = ca.creditor_account_id
                 AND ct.payment_processed IS FALSE
          ), 0.00::numeric) AS awaiting_payout
     FROM public.creditor_accounts ca
     JOIN public.business_units    bu
       ON bu.business_unit_id = ca.business_unit_id
LEFT JOIN public.parties           p
       ON p.party_id = ca.minor_creditor_party_id
    WHERE ca.creditor_account_type = 'MN';

COMMENT ON VIEW public.v_minor_creditor_account_header IS 'One header per MN creditor account, including accounts with no linked party.';
