/**
 * OPAL Program
 *
 * MODULE      : respondent-account-case-information-test-data.sql
 * DESCRIPTION : Synthetic case-information editor and Authority choices for disposable tests.
 *
 * CHANGE HISTORY:
 * Date        Author    Ticket    Nature of Change
 * ----------  --------  --------  ----------------------------------------
 * 03/12/2026  tonymort  PO-11801  Initial case-information fixture.
 */

-- Fictional test-only Authority choices. The existing Party fixture owns account 930001 and BU 31003.
INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, opal_domain, welsh_language)
VALUES (31004, 'P801', 'Different test unit', 'Accounting Division', 'MAINTENANCE', false)
ON CONFLICT (business_unit_id) DO NOTHING;

INSERT INTO public.major_creditors
    (major_creditor_id, business_unit_id, major_creditor_code, name, address_line_1, active, central_authority)
VALUES
    (931201, 31003, 'A801', 'Paris Central Authority', '14 Rue des Tilleuls', true, true),
    (931202, 31003, 'A802', 'Lyon Central Authority', '28 Rue des Acacias', true, true),
    (931203, 31003, 'A803', 'Former Central Authority', '36 Rue des Tilleuls', false, true),
    (931204, 31003, 'A804', 'Regional Payments Office', '45 Rue des Acacias', true, false),
    (931205, 31004, 'A805', 'Different Unit Authority', '52 Rue des Tilleuls', true, true);

INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (931101, 930001, 931201, 'Central Authority');

UPDATE public.respondent_accounts
SET account_comment='Please quote the case reference.', remo_reference='FR/2026/00482', ca_reference='CA/2026/01842'
WHERE respondent_account_id=930001;
