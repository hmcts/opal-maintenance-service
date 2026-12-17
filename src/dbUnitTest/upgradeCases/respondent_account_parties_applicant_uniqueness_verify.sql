/**
 * OPAL Program
 *
 * MODULE      : respondent_account_parties_applicant_uniqueness_verify.sql
 * DESCRIPTION : Verify the new index and preserved predecessor Applicant association.
 *
 * CHANGE HISTORY:
 *
 * Date        Author               Ticket    Nature of Change
 * ----------  -------------------  --------  --------------------------------------
 * 09/12/2026  Senna Semakula-Buuza  PO-12604  Enforce at most one Applicant per Respondent.
 */

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;
SET LOCAL TIME ZONE 'UTC';
DO $guard$
BEGIN
    IF current_database() <> 'opal_maintenance_db_unit_test' OR current_user <> 'postgres' THEN
        RAISE EXCEPTION 'Applicant uniqueness transition requires its disposable database and role';
    END IF;
END;
$guard$;
-- Scenario: The candidate preserves predecessor links and enforces the new rule.
-- Setup: Use the retained predecessor rows captured by the shared upgrade contract.
-- Expected: Only the Applicant index is added, and a second Applicant fails with 23505.
SELECT plan(4);
SELECT results_eq($actual$    SELECT indexname
    FROM pg_indexes
    WHERE schemaname = 'public' AND tablename = 'respondent_account_parties'
    ORDER BY indexname COLLATE "C"
$actual$, $expected$VALUES
    ('respondent_account_parties_applicant_respondent_account_id_idx'::name),
    ('respondent_account_parties_pk'::name),
    ('respondent_account_parties_respondent_account_id_idx'::name)
$expected$, 'candidate adds exactly the Applicant-only index');
SELECT results_eq($actual$
    SELECT respondent_account_party_id, respondent_account_id, associated_account_id, association_type::text
    FROM public.respondent_account_parties
    WHERE respondent_account_id = -12604001
    ORDER BY respondent_account_party_id DESC
$actual$, $expected$VALUES
    (-12604011::bigint, -12604001::bigint, -12604021::bigint, 'Respondent'::text),
    (-12604012::bigint, -12604001::bigint, -12604022::bigint, 'Applicant'::text),
    (-12604013::bigint, -12604001::bigint, -12604023::bigint, 'Central Authority'::text)
$expected$, 'all three synthetic link identities and values match');

SELECT throws_ok($sql$INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
    VALUES (-12604014, -12604001, -12604022, 'Applicant')$sql$,
    '23505', NULL, 'candidate rejects a duplicate of the preserved Applicant');
SELECT results_eq($actual$
    SELECT respondent_account_party_id, respondent_account_id, associated_account_id, association_type::text
    FROM public.respondent_account_parties
    WHERE respondent_account_id = -12604001
    ORDER BY respondent_account_party_id DESC
$actual$, $expected$VALUES
    (-12604011::bigint, -12604001::bigint, -12604021::bigint, 'Respondent'::text),
    (-12604012::bigint, -12604001::bigint, -12604022::bigint, 'Applicant'::text),
    (-12604013::bigint, -12604001::bigint, -12604023::bigint, 'Central Authority'::text)
$expected$, 'all three synthetic link identities and values match');

SELECT * FROM finish();
ROLLBACK;
