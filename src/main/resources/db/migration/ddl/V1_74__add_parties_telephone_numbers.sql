/**
 * OPAL Program
 *
 * MODULE      : V1_74__add_parties_telephone_numbers.sql
 *
 * DESCRIPTION : Append main and other telephone storage for Account Details.
 *
 * CHANGE HISTORY:
 *
 * Date        Author               Ticket    Nature of Change
 * ----------  -------------------  --------  ----------------------------------------
 * 14/12/2026  Senna Semakula-Buuza  PO-11803  Add both nullable telephone columns and their comments.
 */

ALTER TABLE public.parties
    ADD COLUMN main_telephone_number  VARCHAR(35),
    ADD COLUMN other_telephone_number VARCHAR(35);

COMMENT ON COLUMN public.parties.main_telephone_number  IS 'Persist the explicitly mapped main telephone number.';
COMMENT ON COLUMN public.parties.other_telephone_number IS 'Persist the explicitly mapped other telephone number.';
