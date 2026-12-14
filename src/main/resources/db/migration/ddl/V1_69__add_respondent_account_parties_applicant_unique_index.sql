/**
 * OPAL Program
 *
 * MODULE      : V1_69__add_respondent_account_parties_applicant_unique_index.sql
 * DESCRIPTION : Enforce Applicant-only uniqueness across Respondent account associations.
 *
 * CHANGE HISTORY:
 *
 * Date        Author               Ticket    Nature of Change
 * ----------  -------------------  --------  --------------------------------------
 * 09/12/2026  Senna Semakula-Buuza  PO-12604  Enforce at most one Applicant per Respondent.
 */

CREATE UNIQUE INDEX respondent_account_parties_applicant_respondent_account_id_idx
    ON public.respondent_account_parties USING btree (respondent_account_id)
    WHERE association_type = 'Applicant';
