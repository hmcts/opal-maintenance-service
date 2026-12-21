/**
 * OPAL Program
 *
 * MODULE      : V1_89__create_v_major_creditor_account_at_a_glance.sql
 *
 * DESCRIPTION : Expose an At a Glance summary for each linked Major Creditor account.
 *
 * CHANGE HISTORY:
 *
 * Date        Author             Ticket        Nature of Change
 * ----------  -----------------  ------------  ----------------------------------------
 * 21/12/2026  Kamil Abdulsalam    PO-11812      Create the Major Creditor summary view.
 */

CREATE VIEW public.v_major_creditor_account_at_a_glance AS
SELECT ca.creditor_account_id,
       mc.major_creditor_id,
       mc.name,
       mc.address_line_1,
       mc.address_line_2,
       mc.address_line_3,
       mc.address_line_4,
       mc.address_line_5,
       mc.postcode,
       mc.country_id,
       ca.version_number
  FROM public.creditor_accounts ca
  JOIN public.major_creditors   mc
    ON mc.major_creditor_id = ca.major_creditor_id
  JOIN public.business_units    bu
    ON bu.business_unit_id = ca.business_unit_id
 WHERE ca.creditor_account_type = 'MJ';

COMMENT ON VIEW public.v_major_creditor_account_at_a_glance IS 'Read-only summary with one row per MJ creditor account linked to a Major Creditor master and its owning Business Unit.';

COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.creditor_account_id IS 'Identifier of the creditor account.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.major_creditor_id   IS 'Identifier of the linked Major Creditor master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.name                IS 'Display name from the linked Major Creditor master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.address_line_1      IS 'First address line from the linked master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.address_line_2      IS 'Optional second address line from the linked master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.address_line_3      IS 'Optional third address line from the linked master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.address_line_4      IS 'Optional fourth address line from the linked master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.address_line_5      IS 'Optional fifth address line from the linked master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.postcode            IS 'Optional postcode from the linked master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.country_id          IS 'Optional country reference from the linked master.';
COMMENT ON COLUMN public.v_major_creditor_account_at_a_glance.version_number      IS 'Stored optimistic-locking version of the creditor account.';
