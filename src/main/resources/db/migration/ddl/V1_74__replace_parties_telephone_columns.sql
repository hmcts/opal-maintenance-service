/**
 * OPAL Program
 *
 * MODULE      : V1_74__replace_parties_telephone_columns.sql
 *
 * DESCRIPTION : Replace legacy Party telephone storage with the main and other columns.
 *
 * CHANGE HISTORY:
 *
 * Date        Author               Ticket    Nature of Change
 * ----------  -------------------  --------  ----------------------------------------
 * 14/12/2026  Senna Semakula-Buuza  PO-11803  Replace legacy telephone columns with two nullable columns.
 */

ALTER TABLE public.parties
    ADD COLUMN main_telephone_number  VARCHAR(35),
    ADD COLUMN other_telephone_number VARCHAR(35),
    DROP COLUMN telephone_home,
    DROP COLUMN telephone_business,
    DROP COLUMN telephone_mobile;

COMMENT ON COLUMN public.parties.main_telephone_number  IS 'Persist the explicitly mapped main telephone number.';
COMMENT ON COLUMN public.parties.other_telephone_number IS 'Persist the explicitly mapped other telephone number.';
