/**
 * OPAL Program
 *
 * MODULE      : parties_telephone_columns_verify.sql
 *
 * DESCRIPTION : Verify original Party rows and the two empty new telephone fields.
 *
 * CHANGE HISTORY:
 *
 * Date        Author               Ticket    Nature of Change
 * ----------  -------------------  --------  ----------------------------------------
 * 14/12/2026  Senna Semakula-Buuza  PO-11803  Initial transition assertions.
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
\ir ../support/upgrade_contract.sql

SELECT plan(3);

-- -----------------------------------------------------------------------------
-- Scenario: Compare the entire predecessor row set with the candidate.
-- Setup: Load the runner-owned observation and serialize the 25 original columns in physical order.
-- Expected: IDs, values and multiplicity survive exactly, including both approved fixture rows.
-- -----------------------------------------------------------------------------
SELECT pg_temp.opal_contract_load(
    :'opal_contract_json'::jsonb, :'opal_scenario_id',
    :'opal_candidate_version', :'opal_predecessor_version'
) AS party_saved \gset
WITH original_columns AS (
    SELECT party_id, organisation, organisation_name, foreign_authority_reference,
           surname, forenames, title, birth_date, national_insurance_number,
           address_line_1, address_line_2, address_line_3, address_line_4, address_line_5,
           postcode, telephone_home, telephone_business, telephone_mobile, email_1, email_2,
           restrict_personal_information, restriction_reason, country_id, account_type, last_changed_date
    FROM public.parties
), serialized AS (
    SELECT row_to_json(original_columns)::text AS row_text FROM original_columns
)
SELECT is(
    (SELECT coalesce(jsonb_agg(row_text ORDER BY row_text), '[]'::jsonb) FROM serialized),
    :'party_saved'::jsonb -> 'observed' -> 'rows' -> 'public.parties',
    'all original Party rows including identifiers and legacy values survive exactly'
);
SELECT is(
    (SELECT count(*) FROM public.parties WHERE party_id IN (-11803001, -11803002)),
    2::bigint, 'both approved Parties survive'
);
SELECT is(
    (SELECT count(*) FROM public.parties
     WHERE main_telephone_number IS NOT NULL OR other_telephone_number IS NOT NULL),
    0::bigint, 'both added fields are NULL on every predecessor row'
);

SELECT * FROM finish();
ROLLBACK;
