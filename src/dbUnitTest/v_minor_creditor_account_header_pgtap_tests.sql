/**
 * OPAL Program
 *
 * MODULE      : v_minor_creditor_account_header_pgtap_tests.sql
 * DESCRIPTION : Verify Minor Creditor header shape, identity, row scope and payout.
 *
 * CHANGE HISTORY:
 *
 * Date        Author                  Ticket      Nature of Change
 * ----------  ----------------------  ----------  ----------------------------------------
 * 21/12/2026  Senna Semakula-Buuza    PO-11815    Initial pgTAP test suite.
 */
-- OPAL-DB-UPGRADE {"id":"minor_creditor_account_header.create","candidate":"ddl/V1_90__create_v_minor_creditor_account_header.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"view","identity":"public.v_minor_creditor_account_header"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"minor_creditor_account_header.current"}}
\set ON_ERROR_STOP 1
\if :{?opal_assertion_group}
\else
    \set opal_assertion_group minor_creditor_account_header.current
\endif
SELECT :'opal_assertion_group' = 'minor_creditor_account_header.current' AS supported_group \gset
\if :supported_group
\else
    DO $group$ BEGIN RAISE EXCEPTION 'Unknown Minor Creditor header assertion group'; END; $group$;
\endif

BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_catalog;
SELECT plan(9);

-- -----------------------------------------------------------------------------
-- Scenario: Inspect the deployed ordinary view and its complete SQL projection.
-- Setup: The owning migration has run.
-- Expected: The relation is an ordinary view with the fourteen approved names, widths and types.
-- -----------------------------------------------------------------------------
SELECT is(
    (SELECT relkind::text FROM pg_catalog.pg_class WHERE oid = 'public.v_minor_creditor_account_header'::regclass),
    'v'::text, 'header is an ordinary view');
SELECT is(
    (SELECT array_agg(attname::text || ' ' || format_type(atttypid, atttypmod) ORDER BY attnum)
       FROM pg_catalog.pg_attribute
      WHERE attrelid = 'public.v_minor_creditor_account_header'::regclass
        AND attnum > 0 AND NOT attisdropped),
    ARRAY['creditor_account_id bigint',
          'account_number character varying(20)',
          'business_unit_id smallint',
          'business_unit_code character varying(4)',
          'business_unit_name character varying(200)',
          'version_number bigint',
          'party_id bigint',
          'organisation boolean',
          'title character varying(20)',
          'forenames character varying(50)',
          'surname character varying(50)',
          'organisation_name character varying(80)',
          'hold_payout boolean',
          'awaiting_payout numeric']::text[],
    'all header columns have the approved order, names and effective types');

-- -----------------------------------------------------------------------------
-- Scenario: Read linked individual and organisation accounts alongside incomplete and non-MN accounts.
-- Setup: Insert only synthetic rows with explicit keys, split across two owning units.
-- Expected: Each MN account survives exactly once with its own stored values. MJ and CF are absent.
-- -----------------------------------------------------------------------------
INSERT INTO public.countries (
    country_id,
    cjs_code,
    country_name,
    date_used_from,
    active
) VALUES (
    -1181500,
    31815,
    'Synthetic Header Country',
    '2000-01-01',
    TRUE
);

INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    welsh_language
) VALUES (
    31815,
    'H15A',
    'Synthetic Unit A',
    'Area',
    FALSE
), (
    31816,
    'H15B',
    'Synthetic Unit B',
    'Area',
    FALSE
);

INSERT INTO public.parties (
    party_id,
    country_id,
    address_line_1,
    restrict_personal_information,
    account_type,
    organisation,
    title,
    forenames,
    surname,
    organisation_name
) VALUES (
    -1181511,
    -1181500,
    'Fixture A',
    FALSE,
    'Minor Creditor',
    FALSE,
    'Mx',
    'Fixture',
    'Individual',
    NULL
), (
    -1181512,
    -1181500,
    'Fixture B',
    FALSE,
    'Minor Creditor',
    TRUE,
    NULL,
    NULL,
    NULL,
    'Synthetic Organisation'
);

INSERT INTO public.creditor_accounts (
    creditor_account_id,
    account_number,
    business_unit_id,
    version_number,
    minor_creditor_party_id,
    creditor_account_type,
    from_suspense,
    hold_payout,
    pay_by_bacs
) VALUES (
    -1181501,
    'HDR-A',
    31815,
    7,
    -1181511,
    'MN',
    FALSE,
    TRUE,
    FALSE
), (
    -1181502,
    'HDR-B',
    31816,
    9,
    -1181512,
    'MN',
    FALSE,
    FALSE,
    FALSE
), (
    -1181503,
    'HDR-C',
    31815,
    NULL,
    NULL,
    'MN',
    FALSE,
    FALSE,
    FALSE
), (
    -1181504,
    'HDR-D',
    31816,
    1,
    -1181512,
    'MN',
    FALSE,
    TRUE,
    FALSE
), (
    -1181505,
    'HDR-E',
    31815,
    1,
    NULL,
    'MJ',
    FALSE,
    FALSE,
    FALSE
), (
    -1181506,
    'HDR-F',
    31815,
    1,
    NULL,
    'CF',
    FALSE,
    FALSE,
    FALSE
);

INSERT INTO public.creditor_transactions (
    creditor_transaction_id,
    creditor_account_id,
    posted_date,
    transaction_type,
    transaction_amount,
    payment_processed
) VALUES (
    -1181521,
    -1181501,
    '2001-01-02',
    'BACS',
    10.25,
    FALSE
), (
    -1181522,
    -1181501,
    '2026-12-01',
    'CHEQUE',
    2.75,
    FALSE
), (
    -1181523,
    -1181501,
    '2026-12-02',
    'BACS',
    80,
    TRUE
), (
    -1181524,
    -1181501,
    '2026-12-03',
    'CHEQUE',
    90,
    NULL
), (
    -1181525,
    -1181502,
    '2002-01-03',
    'RICHEQ',
    2.4,
    FALSE
), (
    -1181526,
    -1181502,
    '2026-11-01',
    'CANCHQ',
    5,
    FALSE
), (
    -1181527,
    -1181504,
    '2020-01-01',
    'BACS',
    19,
    TRUE
), (
    -1181528,
    -1181504,
    '2025-01-01',
    'CHEQUE',
    21,
    NULL
);

SELECT results_eq(
    $$SELECT creditor_account_id FROM public.v_minor_creditor_account_header
       WHERE creditor_account_id BETWEEN -1181506 AND -1181501 ORDER BY creditor_account_id DESC$$,
    $$VALUES (-1181501::bigint), (-1181502::bigint), (-1181503::bigint), (-1181504::bigint)$$,
    'only MN accounts appear, once each, including the missing-party account');
SELECT results_eq(
    $$SELECT jsonb_build_array(creditor_account_id, account_number, business_unit_id,
                               business_unit_code, business_unit_name, version_number, party_id,
                               organisation, title, forenames, surname, organisation_name, hold_payout)
        FROM public.v_minor_creditor_account_header
       WHERE creditor_account_id IN (-1181501, -1181502, -1181503)
       ORDER BY creditor_account_id DESC$$,
    $$VALUES ('[-1181501,"HDR-A",31815,"H15A","Synthetic Unit A",7,-1181511,false,"Mx","Fixture","Individual",null,true]'::jsonb),
             ('[-1181502,"HDR-B",31816,"H15B","Synthetic Unit B",9,-1181512,true,null,null,null,"Synthetic Organisation",false]'::jsonb),
             ('[-1181503,"HDR-C",31815,"H15A","Synthetic Unit A",null,null,null,null,null,null,null,false]'::jsonb)$$,
    'owning units, names, party, version and hold values survive including source nulls');

-- -----------------------------------------------------------------------------
-- Scenario: Read each creditor's current payout.
-- Setup: A and B have independent older and newer payments. A also has true and null flags.
-- Expected: A totals 13.00 and B totals 7.40. No transactions and all-excluded transactions both give zero.
-- -----------------------------------------------------------------------------
SELECT results_eq(
    $$SELECT awaiting_payout FROM public.v_minor_creditor_account_header WHERE creditor_account_id = -1181501$$,
    $$VALUES (13.00::numeric)$$, 'A includes only its own unprocessed payments across dates');
SELECT results_eq(
    $$SELECT awaiting_payout FROM public.v_minor_creditor_account_header WHERE creditor_account_id = -1181502$$,
    $$VALUES (7.40::numeric)$$, 'B includes only its own unprocessed payments across dates');
SELECT results_eq(
    $$SELECT creditor_account_id, awaiting_payout FROM public.v_minor_creditor_account_header
       WHERE creditor_account_id IN (-1181503, -1181504) ORDER BY creditor_account_id DESC$$,
    $$VALUES (-1181503::bigint, 0.00::numeric), (-1181504::bigint, 0.00::numeric)$$,
    'empty and all-excluded sets retain a header with numeric zero');

-- -----------------------------------------------------------------------------
-- Scenario: Read after processing changes and a signed adjustment.
-- Setup: Mark A's smaller payment processed, reread both, then add a negative payment to B.
-- Expected: The next reads show 10.25 and 7.40, followed by B at -1.25.
-- -----------------------------------------------------------------------------
UPDATE public.creditor_transactions
   SET payment_processed = TRUE
 WHERE creditor_transaction_id = -1181522 AND creditor_account_id = -1181501;
SELECT results_eq(
    $$SELECT creditor_account_id, awaiting_payout FROM public.v_minor_creditor_account_header
       WHERE creditor_account_id IN (-1181501, -1181502) ORDER BY creditor_account_id DESC$$,
    $$VALUES (-1181501::bigint, 10.25::numeric), (-1181502::bigint, 7.40::numeric)$$,
    'a reread uses the current flag and leaves the other account unchanged');

INSERT INTO public.creditor_transactions (
    creditor_transaction_id,
    creditor_account_id,
    posted_date,
    transaction_type,
    transaction_amount,
    payment_processed
) VALUES (
    -1181529,
    -1181502,
    '2000-03-04',
    'CANCHQ',
    -8.65,
    FALSE
);
SELECT results_eq(
    $$SELECT awaiting_payout FROM public.v_minor_creditor_account_header WHERE creditor_account_id = -1181502$$,
    $$VALUES (-1.25::numeric)$$, 'an unprocessed adjustment can produce a negative payout');

SELECT * FROM finish();
ROLLBACK;
