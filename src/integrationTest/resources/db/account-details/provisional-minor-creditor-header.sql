-- PROVISIONAL BACKEND FIXTURE PO-11788: production view delivery belongs to DB ticket PO-11815.
-- Apply after Flyway, only to disposable integration or isolated Account Details databases.
-- Run the whole file in one transaction and fail on errors. Never replace a delivered view.
-- Real account/party/BU joins are exercised; only the absent payment source is test-owned.

CREATE SCHEMA IF NOT EXISTS account_details_contract_fixture;

CREATE TABLE account_details_contract_fixture.minor_creditor_payments (
    payment_id          BIGINT  NOT NULL,
    creditor_account_id BIGINT  NOT NULL,
    amount              NUMERIC NOT NULL,
    payment_processed   BOOLEAN,
    transaction_date    DATE    NOT NULL,
    CONSTRAINT minor_creditor_header_payments_pk PRIMARY KEY (payment_id),
    CONSTRAINT minor_creditor_header_payments_account_fk
        FOREIGN KEY (creditor_account_id) REFERENCES public.creditor_accounts (creditor_account_id)
);

CREATE VIEW public.v_minor_creditor_account_header AS
SELECT a.creditor_account_id,
       a.account_number,
       a.business_unit_id,
       b.business_unit_code,
       b.business_unit_name,
       a.version_number,
       p.party_id,
       p.organisation,
       p.title,
       p.forenames,
       p.surname,
       p.organisation_name,
       a.hold_payout,
       COALESCE(payments.awaiting_payout, 0.00::NUMERIC) AS awaiting_payout
  FROM public.creditor_accounts a
  JOIN public.business_units b ON b.business_unit_id = a.business_unit_id
  LEFT JOIN public.parties p ON p.party_id = a.minor_creditor_party_id
  LEFT JOIN (
      SELECT creditor_account_id,
             SUM(amount) AS awaiting_payout
        FROM account_details_contract_fixture.minor_creditor_payments
       WHERE payment_processed IS FALSE
       GROUP BY creditor_account_id
  ) payments ON payments.creditor_account_id = a.creditor_account_id
 WHERE a.creditor_account_type = 'MN';

COMMENT ON VIEW public.v_minor_creditor_account_header IS
    'PROVISIONAL BACKEND FIXTURE PO-11788: reconcile with PO-11815 before provider integration acceptance';
