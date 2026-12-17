/**
 * OPAL Program
 *
 * MODULE      : V1_79__create_flyway_trial_order.sql
 *
 * DESCRIPTION : Create an empty table for the out-of-sequence Flyway trial.
 *
 * CHANGE HISTORY:
 *
 * Date        Author        Ticket        Nature of Change
 * ----------  ------------  ------------  ----------------------------------------
 * 17/12/2026  Chris Larkin  PO-12530      Create the trial table.
 */

CREATE TABLE public.flyway_trial_order (
    trial_id INTEGER PRIMARY KEY
);

COMMENT ON TABLE public.flyway_trial_order IS 'Temporary Flyway out-of-sequence trial';
COMMENT ON COLUMN public.flyway_trial_order.trial_id IS 'Synthetic trial identifier';
