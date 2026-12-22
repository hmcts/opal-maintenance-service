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
 * 22/12/2026  Kamil Abdulsalam  PO-11813      Document the view and its ten columns.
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

COMMENT ON VIEW public.v_major_creditor_account_header IS 'One header per linked Major Creditor account, including its owning business unit, payout hold and amount awaiting payout.';

COMMENT ON COLUMN public.v_major_creditor_account_header.creditor_account_id   IS 'Identifier of the creditor account represented by this header.';
COMMENT ON COLUMN public.v_major_creditor_account_header.account_number        IS 'Creditor account number, unique within the owning business unit.';
COMMENT ON COLUMN public.v_major_creditor_account_header.creditor_account_type IS 'Creditor account type. Every account in this view has type MJ (Major Creditor).';
COMMENT ON COLUMN public.v_major_creditor_account_header.major_creditor_id     IS 'Identifier of the major creditor linked to this account. A major creditor can have multiple accounts.';
COMMENT ON COLUMN public.v_major_creditor_account_header.major_creditor_name   IS 'Name recorded for the linked major creditor.';
COMMENT ON COLUMN public.v_major_creditor_account_header.business_unit_id      IS 'Identifier of the business unit that owns the creditor account.';
COMMENT ON COLUMN public.v_major_creditor_account_header.business_unit_name    IS 'Name of the business unit that owns the creditor account.';
COMMENT ON COLUMN public.v_major_creditor_account_header.version_number        IS 'Version number recorded on the creditor account. May be null.';
COMMENT ON COLUMN public.v_major_creditor_account_header.hold_payout           IS 'Whether payouts are on hold for this creditor account.';
COMMENT ON COLUMN public.v_major_creditor_account_header.awaiting_payout       IS 'Signed sum of amounts posted to this account strictly after its latest BACS or CHEQUE posting. Includes all postings if neither type exists. Returns zero if no postings qualify.';
