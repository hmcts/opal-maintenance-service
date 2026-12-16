/**
 * OPAL Program
 *
 * MODULE      : V1_81__create_v_applicant_accounts_header.sql
 * DESCRIPTION : Expose published RM Applicant headers and eligible awaiting payout.
 * CHANGE HISTORY:
 * Date        Author                Ticket    Nature of Change
 * ----------  --------------------  --------  ---------------------------------
 * 16/12/2026  Senna Semakula-Buuza   PO-11806  Create the Applicant account header view.
 */

CREATE VIEW public.v_applicant_accounts_header AS
SELECT
    header.applicant_account_id,
    header.respondent_account_id,
    header.applicant_account_party_id,
    header.party_id,
    header.account_number,
    header.business_unit_id,
    header.business_unit_code,
    header.version_number,
    header.organisation,
    header.title,
    header.forenames,
    header.surname,
    header.organisation_name,
    header.is_creditor,
    CASE WHEN header.is_creditor THEN (
        SELECT COALESCE(SUM(ct.transaction_amount), 0::numeric)
        FROM public.creditor_transactions AS ct
        WHERE ct.creditor_account_id = header.applicant_account_id
          AND ct.payment_processed IS FALSE
    ) ELSE NULL::numeric END AS awaiting_payout,
    header.hold_payout
FROM (
    SELECT
        ca.creditor_account_id AS applicant_account_id,
        rap.respondent_account_id,
        rap.respondent_account_party_id AS applicant_account_party_id,
        p.party_id,
        ca.account_number,
        ca.business_unit_id,
        bu.business_unit_code,
        ca.version_number,
        p.organisation,
        p.title,
        p.forenames,
        p.surname,
        p.organisation_name,
        EXISTS (
            SELECT 1
            FROM public.order_terms AS ot
            WHERE ot.respondent_account_id = rap.respondent_account_id
              AND ot.creditor_account_id = ca.creditor_account_id
        ) AS is_creditor,
        ca.hold_payout
    FROM public.respondent_account_parties AS rap
    INNER JOIN public.creditor_accounts AS ca
        ON ca.creditor_account_id = rap.associated_account_id
    INNER JOIN public.parties AS p
        ON p.party_id = ca.minor_creditor_party_id
    INNER JOIN public.business_units AS bu
        ON bu.business_unit_id = ca.business_unit_id
    WHERE rap.association_type = 'Applicant'
) AS header;

COMMENT ON VIEW public.v_applicant_accounts_header IS 'One row per published Applicant association. Creditor eligibility is determined for the linked Respondent case.';
COMMENT ON COLUMN public.v_applicant_accounts_header.applicant_account_id        IS 'Creditor account identifier reached through the Applicant association.';
COMMENT ON COLUMN public.v_applicant_accounts_header.respondent_account_id       IS 'Respondent account identifier for the case linked by the Applicant association.';
COMMENT ON COLUMN public.v_applicant_accounts_header.applicant_account_party_id  IS 'Primary key of the Applicant association and row identity of this view.';
COMMENT ON COLUMN public.v_applicant_accounts_header.party_id                    IS 'Party identifier reached through the Applicant creditor account.';
COMMENT ON COLUMN public.v_applicant_accounts_header.account_number              IS 'Stored Applicant creditor account number.';
COMMENT ON COLUMN public.v_applicant_accounts_header.business_unit_id            IS 'Identifier of the business unit owning the Applicant creditor account.';
COMMENT ON COLUMN public.v_applicant_accounts_header.business_unit_code          IS 'Code of the business unit owning the Applicant creditor account.';
COMMENT ON COLUMN public.v_applicant_accounts_header.version_number              IS 'Stored creditor account version, including NULL when no version is recorded.';
COMMENT ON COLUMN public.v_applicant_accounts_header.organisation                IS 'Stored indicator that the Applicant party is an organisation.';
COMMENT ON COLUMN public.v_applicant_accounts_header.title                       IS 'Stored title of an individual Applicant.';
COMMENT ON COLUMN public.v_applicant_accounts_header.forenames                   IS 'Stored forenames of an individual Applicant.';
COMMENT ON COLUMN public.v_applicant_accounts_header.surname                     IS 'Stored surname of an individual Applicant.';
COMMENT ON COLUMN public.v_applicant_accounts_header.organisation_name           IS 'Stored name of an organisation Applicant.';
COMMENT ON COLUMN public.v_applicant_accounts_header.is_creditor                 IS 'True when an order term matches both the Applicant creditor account and the linked Respondent.';
COMMENT ON COLUMN public.v_applicant_accounts_header.awaiting_payout             IS 'Signed sum of unprocessed creditor transactions across all dates, zero for an eligible empty set and NULL when ineligible.';
COMMENT ON COLUMN public.v_applicant_accounts_header.hold_payout                 IS 'Stored creditor account payout hold on every row. The caller applies conditional display.';
