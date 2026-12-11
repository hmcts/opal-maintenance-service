/**
 * OPAL Program
 *
 * MODULE      : V1_71__add_respondent_account_parties_reverse_index.sql
 *
 * DESCRIPTION : Index typed reverse lookups from a Respondent party or Applicant
 *               creditor account to its case.
 *
 * CHANGE HISTORY:
 *
 * Date        Author           Ticket        Nature of Change
 * ----------  ---------------  ------------  ----------------------------------------
 * 11/12/2026  Kamil Abdulsalam PO-12573      Add the non-unique reverse lookup index.
 */
CREATE INDEX rap_association_type_associated_account_id_idx
    ON public.respondent_account_parties USING btree (association_type, associated_account_id);
