/**
 * OPAL Program
 *
 * MODULE      : V1_70__create_v_search_minor_creditor_accounts.sql
 *
 * DESCRIPTION : Expose distinct Minor Creditor account and Respondent case associations for Search Cases.
 *
 * CHANGE HISTORY:
 *
 * Date        Author           Ticket        Nature of Change
 * ----------  ---------------  ------------  ----------------------------------------
 * 10/12/2026  Kamil Abdulsalam PO-12575      Create the Minor Creditor case association view.
 */

CREATE VIEW public.v_search_minor_creditor_accounts AS
SELECT DISTINCT
       ca.creditor_account_id,
       ca.account_number,
       ca.business_unit_id,
       p.party_id,
       p.organisation,
       p.surname,
       p.forenames,
       p.organisation_name,
       p.postcode,
       ot.respondent_account_id
FROM public.creditor_accounts AS ca
JOIN public.parties AS p ON p.party_id = ca.minor_creditor_party_id
JOIN public.order_terms AS ot ON ot.creditor_account_id = ca.creditor_account_id
WHERE ca.creditor_account_type = 'MN';

COMMENT ON VIEW public.v_search_minor_creditor_accounts
    IS 'One row per linked Minor Creditor account and Respondent case. The Business Unit belongs to the creditor account.';
