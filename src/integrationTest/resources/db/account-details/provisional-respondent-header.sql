-- PROVISIONAL BACKEND FIXTURE: not the DB team's Header view implementation.
-- Apply after Flyway and provisional-respondent-summary.sql, only to a disposable Account Details database.
-- Execute the whole file in one transaction and fail on errors; never replace a delivered view.
-- Nullable backing values permit invalid-result tests; required API fields remain mandatory.

CREATE TABLE account_details_contract_fixture.respondent_header (
    fixture_row_id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    respondent_account_id         BIGINT NOT NULL,
    business_unit_id              SMALLINT NOT NULL,
    version_number                BIGINT,
    business_unit_code            VARCHAR(4),
    business_unit_name            VARCHAR(200),
    account_number                VARCHAR(20),
    casefile_type                 TEXT,
    account_status                TEXT,
    respondent_title              VARCHAR(20),
    respondent_forenames          VARCHAR(50),
    respondent_surname            VARCHAR(50),
    account_balance               NUMERIC,
    total_arrears                 NUMERIC,
    date_arrears_last_updated      TIMESTAMP
);

CREATE VIEW public.v_respondent_accounts_header AS
SELECT respondent_account_id,
       business_unit_id,
       version_number,
       business_unit_code,
       business_unit_name,
       account_number,
       casefile_type,
       account_status,
       respondent_title,
       respondent_forenames,
       respondent_surname,
       account_balance,
       total_arrears,
       date_arrears_last_updated
  FROM account_details_contract_fixture.respondent_header;

COMMENT ON VIEW public.v_respondent_accounts_header IS
    'PROVISIONAL BACKEND FIXTURE: reconcile with DB-team delivery before final integration acceptance';
