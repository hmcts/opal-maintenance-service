/**
 * OPAL Program
 *
 * MODULE      : parties_telephone_drop_prepare.sql
 *
 * DESCRIPTION : Prepare the approved drop predecessor scenario.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                Ticket    Nature of Change
 * ----------  --------------------  --------  ----------------------------------------
 * 14/12/2026  Senna Semakula-Buuza  PO-11803  Add approved synthetic preparation.
 */
\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';

-- Scenario: Establish the approved predecessor rows before shared capture.
-- Setup: Select one unambiguous seeded Country and guard test-owned identities.
-- Expected: The live predecessor writer and directly inserted controls have exact values.
DO $guard$
BEGIN
    IF current_database() <> 'opal_maintenance_db_unit_test' OR current_user <> 'postgres'
       OR EXISTS (SELECT 1 FROM public.parties
                  WHERE party_id IN (-11802012, -11802011) OR surname = 'Synthetic drop party') THEN
        RAISE EXCEPTION 'PO-11803 synthetic preparation target or fixture collision';
    END IF;
END;
$guard$;
SELECT min(country_id) AS ref_id, cjs_code AS ref_code FROM public.countries
GROUP BY cjs_code HAVING count(*) = 1 ORDER BY cjs_code LIMIT 1 \gset

SELECT plan(3);
CALL public.p_insert_parties(
    json_build_object('organisation', false,
        'individual_details', json_build_object('surname', 'Synthetic drop party'),
        'address', json_build_object('address_line_1', 'Synthetic Road', 'cjs_code', :ref_code),
        'contact_details', json_build_object('main_telephone_number', 'D-MAIN',
                                              'other_telephone_number', 'D-OTHER')),
    'Respondent', NULL
) \gset
SELECT results_eq(
    format('SELECT telephone_home::text, telephone_business::text, telephone_mobile::text,
                   main_telephone_number::text, other_telephone_number::text
            FROM public.parties WHERE party_id = %L AND surname = %L', :'po_party_id', 'Synthetic drop party'),
    $wanted$VALUES (NULL::text, NULL::text, NULL::text, 'D-MAIN'::text, 'D-OTHER'::text)$wanted$,
    'the predecessor writer returns the ID of the expected five-column row'
);

INSERT INTO public.parties (party_id, address_line_1, restrict_personal_information, country_id,
    telephone_home, telephone_business, telephone_mobile, main_telephone_number, other_telephone_number)
VALUES (-11802012, 'Synthetic control', false, :ref_id, 'H-1', 'B-2', 'M-3', 'NEW-4', 'NEW-5'),
       (-11802011, 'Synthetic legacy', false, :ref_id, 'OLD-H', 'OLD-B', 'OLD-M', NULL, NULL);
SELECT is(
    (SELECT ARRAY[telephone_home, telephone_business, telephone_mobile,
                  main_telephone_number, other_telephone_number]::text[]
     FROM public.parties WHERE party_id = -11802012),
    ARRAY['H-1', 'B-2', 'M-3', 'NEW-4', 'NEW-5'], 'unrelated control has five distinct values'
);
SELECT is(
    (SELECT ARRAY[telephone_home, telephone_business, telephone_mobile,
                  main_telephone_number, other_telephone_number]::text[]
     FROM public.parties WHERE party_id = -11802011),
    ARRAY['OLD-H', 'OLD-B', 'OLD-M', NULL, NULL]::text[], 'legacy-only row precedes the drop'
);

SELECT * FROM finish();
COMMIT;
