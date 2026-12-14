/**
 * OPAL Program
 *
 * MODULE      : parties_telephone_columns_prepare.sql
 *
 * DESCRIPTION : Seed the two approved predecessor Parties for the telephone addition.
 *
 * CHANGE HISTORY:
 *
 * Date        Author               Ticket    Nature of Change
 * ----------  -------------------  --------  ----------------------------------------
 * 14/12/2026  Senna Semakula-Buuza  PO-11803  Initial predecessor fixture.
 */
\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SET LOCAL TIME ZONE 'UTC';

DO $guard$
BEGIN
    IF current_database() <> 'opal_maintenance_db_unit_test' OR current_user <> 'postgres' THEN
        RAISE EXCEPTION 'PO-11803 requires the disposable DB test target';
    END IF;
END;
$guard$;

SELECT plan(3);

-- -----------------------------------------------------------------------------
-- Scenario: Exercise the pre-expansion telephone contract.
-- Setup: The real predecessor has a seeded Country. Explicit negative IDs avoid sequence use.
-- Expected: Both fixtures exist exactly once with the specified legacy values before capture.
-- -----------------------------------------------------------------------------
SELECT is(
    (SELECT count(*) FROM pg_attribute
     WHERE attrelid = 'public.parties'::regclass AND NOT attisdropped
       AND attname IN ('main_telephone_number', 'other_telephone_number')),
    0::bigint, 'neither target column exists at the predecessor'
);

INSERT INTO public.parties (
    party_id, address_line_1, restrict_personal_information, country_id,
    telephone_home, telephone_business, telephone_mobile
)
SELECT f.id, f.address, false, (SELECT min(country_id) FROM public.countries),
       f.home_number, f.business_number, f.mobile_number
FROM (VALUES
    (-11803001::bigint, 'Synthetic subject', 'HOME-A', 'BUSINESS-B', 'MOBILE-C'),
    (-11803002::bigint, 'Synthetic unrelated Party', NULL, NULL, NULL)
) AS f(id, address, home_number, business_number, mobile_number);

SELECT is(
    (SELECT count(*) FROM public.parties WHERE party_id IN (-11803001, -11803002)),
    2::bigint, 'both approved identities are present'
);
SELECT results_eq(
    $actual$SELECT party_id, telephone_home::text, telephone_business::text, telephone_mobile::text
            FROM public.parties WHERE party_id IN (-11803001, -11803002)
            ORDER BY party_id$actual$,
    $expected$VALUES (-11803002::bigint, NULL::text, NULL::text, NULL::text),
                     (-11803001::bigint, 'HOME-A', 'BUSINESS-B', 'MOBILE-C')$expected$,
    'independent legacy telephone values and unrelated row precede migration'
);

SELECT * FROM finish();
COMMIT;
