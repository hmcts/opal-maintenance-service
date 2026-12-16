/**
 * OPAL Program
 *
 * MODULE      : V1_86__create_v_respondent_accounts_header.sql
 *
 * DESCRIPTION : Expose Respondent header identity and stored financial values.
 *
 * CHANGE HISTORY:
 *
 * Date        Author            Ticket        Nature of Change
 * ----------  ----------------  ------------  ----------------------------------------
 * 16/12/2026  Kamil Abdulsalam  PO-11817      Create the Respondent account header view.
 */

CREATE VIEW public.v_respondent_accounts_header AS
SELECT ra.respondent_account_id,
       ra.account_number,
       ra.version_number,
       ra.casefile_type,
       ra.account_status,
       p.party_id,
       p.title,
       p.forenames,
       p.surname,
       p.birth_date,
       bu.business_unit_id,
       bu.business_unit_code,
       ra.account_balance,
       ra.total_arrears
  FROM public.respondent_accounts        AS ra
  JOIN public.respondent_account_parties AS rap
    ON rap.respondent_account_id = ra.respondent_account_id
   AND rap.association_type      = 'Respondent'
  JOIN public.parties                    AS p
    ON p.party_id = rap.associated_account_id
  JOIN public.business_units             AS bu
    ON bu.business_unit_id = ra.business_unit_id;

COMMENT ON VIEW public.v_respondent_accounts_header
    IS 'Published Respondent account header with its Respondent party, owning Business Unit, stored balance and arrears.';
