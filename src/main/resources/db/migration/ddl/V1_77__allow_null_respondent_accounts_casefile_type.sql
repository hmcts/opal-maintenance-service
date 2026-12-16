/**
 * OPAL Program
 *
 * MODULE      : V1_77__allow_null_respondent_accounts_casefile_type.sql
 *
 * DESCRIPTION : Allow unknown case types on migrated live Respondent accounts.
 *
 * CHANGE HISTORY:
 *
 * Date        Author            Ticket        Nature of Change
 * ----------  ----------------  ------------  ----------------------------------------
 * 14/12/2026  Kamil Abdulsalam  PO-11804      Permit SQL NULL for unknown live case types.
 */

ALTER TABLE public.respondent_accounts ALTER COLUMN casefile_type DROP NOT NULL;
COMMENT ON COLUMN public.respondent_accounts.casefile_type IS 'REMO In, REMO Out, or REMO Out (CMS) casefile type. SQL NULL when the case type is unknown on a migrated Respondent account.';
