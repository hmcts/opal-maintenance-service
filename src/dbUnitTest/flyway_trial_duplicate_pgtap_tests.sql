/**
 * OPAL Program
 *
 * MODULE      : flyway_trial_duplicate_pgtap_tests.sql
 *
 * DESCRIPTION : Verify the trial table after fresh installation and upgrade.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 17/12/2026  Chris Larkin  PO-12530      Initial pgTAP test suite.
 */

-- OPAL-DB-UPGRADE {"id":"flyway_trial_duplicate.create","candidate":"ddl/V1_78__create_flyway_trial_duplicate.sql","scope":"both","data":"migration-created-only","contract":{"type":"additive","objects":{"created":[{"kind":"table","identity":"public.flyway_trial_duplicate"}],"replaced":[]},"preserve":{"rows":[],"tables":[],"routines":[],"enums":[],"sequences":[]},"assertion":"flyway_trial_duplicate.schema"}}

\set ON_ERROR_STOP on
BEGIN;
CREATE EXTENSION IF NOT EXISTS pgtap;
SET LOCAL search_path = public, pg_temp;

SELECT plan(2);

-- -----------------------------------------------------------------------------
-- Scenario: The renumbered migration creates the trial table.
-- Setup: Inspect the schema after Flyway applies the registered migration.
-- Expected: The table exists and trial_id is its primary key.
-- -----------------------------------------------------------------------------
SELECT has_table('public', 'flyway_trial_duplicate', 'Flyway created the trial table');
SELECT col_is_pk('public', 'flyway_trial_duplicate', 'trial_id', 'trial_id is the primary key');

SELECT * FROM finish();
ROLLBACK;
