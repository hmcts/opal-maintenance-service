/**
 * OPAL Program
 *
 * MODULE      : V1_90__create_v_major_creditor_account_header.sql
 *
 * DESCRIPTION : Return Major Creditor account headers and the amount awaiting payout.
 *
 * CHANGE HISTORY:
 *
 * Date        Author            Ticket        Nature of Change
 * ----------  ----------------  ------------  ----------------------------------------
 * 21/12/2026  Kamil Abdulsalam  PO-11813      Create the Major Creditor account header view.
 */

CREATE VIEW public.v_major_creditor_account_header AS
            SELECT ca.creditor_account_id,
                   ca.account_number,
                   ca.creditor_account_type,
                   mc.major_creditor_id,
                   mc.name                           AS major_creditor_name,
                   bu.business_unit_id,
                   bu.business_unit_name,
                   ca.version_number,
                   ca.hold_payout,
                   COALESCE(payout.total, 0.00)      AS awaiting_payout
              FROM public.creditor_accounts          ca
              JOIN public.major_creditors            mc
                ON mc.major_creditor_id = ca.major_creditor_id
              JOIN public.business_units             bu
                ON bu.business_unit_id = ca.business_unit_id
CROSS JOIN LATERAL (
                       SELECT MAX(ct.posted_date) AS cutoff
                         FROM public.creditor_transactions ct
                        WHERE ct.creditor_account_id = ca.creditor_account_id
                          AND ct.transaction_type IN ('BACS', 'CHEQUE')
                   ) marker
CROSS JOIN LATERAL (
                       SELECT SUM(ct.transaction_amount) AS total
                         FROM public.creditor_transactions ct
                        WHERE ct.creditor_account_id = ca.creditor_account_id
                          AND (marker.cutoff IS NULL OR ct.posted_date > marker.cutoff)
                   ) payout
             WHERE ca.creditor_account_type = 'MJ';
