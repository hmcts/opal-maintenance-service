/**
 * OPAL Program
 *
 * MODULE      : V1_76__drop_parties_legacy_telephone_columns.sql
 *
 * DESCRIPTION : Remove the three retired Party telephone columns after the writer switch.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                Ticket    Nature of Change
 * ----------  --------------------  --------  ----------------------------------------
 * 14/12/2026  Senna Semakula-Buuza  PO-11803  Remove legacy telephone storage.
 */

ALTER TABLE public.parties
    DROP COLUMN telephone_home,
    DROP COLUMN telephone_business,
    DROP COLUMN telephone_mobile;
