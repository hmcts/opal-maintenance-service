/**
 * OPAL Program
 *
 * MODULE      : V1_78__create_flyway_trial_duplicate.sql
 *
 * DESCRIPTION : Create an empty table for the disposable Flyway numbering trial.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 17/12/2026  Chris Larkin  PO-12530      Create the trial table.
 */

CREATE TABLE public.flyway_trial_duplicate (
    trial_id INTEGER PRIMARY KEY
);

COMMENT ON TABLE public.flyway_trial_duplicate IS 'Temporary Flyway renumbering trial';
COMMENT ON COLUMN public.flyway_trial_duplicate.trial_id IS 'Synthetic trial identifier';
