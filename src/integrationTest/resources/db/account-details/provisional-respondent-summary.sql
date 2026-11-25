-- PROVISIONAL BACKEND FIXTURE: this is not the DB team's view implementation.
-- Apply after the real Flyway baseline, only to the disposable Account Details database.
-- The aliases, types and multiplicity below are a proposed consumer contract, not an agreed DB contract.
-- CREATE VIEW deliberately fails if the real view already exists; never replace a delivered view.
-- The caller must execute this entire file in one transaction and fail on SQL errors.

CREATE SCHEMA account_details_contract_fixture;

-- Separate fixture identity permits multiple rows for an account, so the backend can exercise ambiguity.
-- This table supplies projected values directly. It does not reproduce or verify production joins.
CREATE TABLE account_details_contract_fixture.respondent_summary (
    fixture_row_id                         BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    respondent_account_id                  BIGINT NOT NULL,
    business_unit_id                       SMALLINT NOT NULL,
    version_number                         BIGINT NOT NULL,
    respondent_party_id                    BIGINT,
    respondent_title                       VARCHAR(20),
    respondent_forenames                   VARCHAR(50),
    respondent_surname                     VARCHAR(50),
    respondent_birth_date                  DATE,
    respondent_restrict_personal_information BOOLEAN,
    respondent_address_line_1              VARCHAR(35),
    respondent_address_line_2              VARCHAR(35),
    respondent_address_line_3              VARCHAR(35),
    respondent_address_line_4              VARCHAR(35),
    respondent_address_line_5              VARCHAR(35),
    respondent_postcode                    VARCHAR(10),
    respondent_country_id                  BIGINT,
    respondent_country_name                TEXT,
    respondent_primary_email_address       VARCHAR(80),
    applicant_account_party_id             BIGINT,
    applicant_account_id                   BIGINT,
    applicant_account_number               VARCHAR(20),
    applicant_party_id                     BIGINT,
    applicant_organisation                 BOOLEAN,
    applicant_title                        VARCHAR(20),
    applicant_forenames                    VARCHAR(50),
    applicant_surname                      VARCHAR(50),
    applicant_organisation_name            VARCHAR(80),
    applicant_restrict_personal_information BOOLEAN,
    applicant_primary_email_address        VARCHAR(80),
    account_comment                        TEXT,
    central_authority_id                   BIGINT,
    central_authority_name                 VARCHAR(100),
    remo_reference                         VARCHAR(20),
    ca_reference                           VARCHAR(50),
    date_arrears_last_updated              TIMESTAMP
);

CREATE VIEW public.v_respondent_accounts_summary AS
SELECT respondent_account_id,
       business_unit_id,
       version_number,
       respondent_party_id,
       respondent_title,
       respondent_forenames,
       respondent_surname,
       respondent_birth_date,
       respondent_restrict_personal_information,
       respondent_address_line_1,
       respondent_address_line_2,
       respondent_address_line_3,
       respondent_address_line_4,
       respondent_address_line_5,
       respondent_postcode,
       respondent_country_id,
       respondent_country_name,
       respondent_primary_email_address,
       applicant_account_party_id,
       applicant_account_id,
       applicant_account_number,
       applicant_party_id,
       applicant_organisation,
       applicant_title,
       applicant_forenames,
       applicant_surname,
       applicant_organisation_name,
       applicant_restrict_personal_information,
       applicant_primary_email_address,
       account_comment,
       central_authority_id,
       central_authority_name,
       remo_reference,
       ca_reference,
       date_arrears_last_updated
  FROM account_details_contract_fixture.respondent_summary;

COMMENT ON VIEW public.v_respondent_accounts_summary IS
    'PROVISIONAL BACKEND FIXTURE: replace with the DB team migration before final integration verification';
