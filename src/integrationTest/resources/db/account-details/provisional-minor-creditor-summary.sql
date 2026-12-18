-- PROVISIONAL BACKEND FIXTURE PO-11789: production view delivery belongs to PO-11816.
-- Apply after Flyway, only to disposable integration or isolated Account Details databases.
-- This CREATE must fail if a provider already exists; never replace a delivered view.

CREATE SCHEMA IF NOT EXISTS account_details_contract_fixture;

CREATE VIEW public.v_minor_creditor_accounts_summary AS
SELECT a.creditor_account_id,
       a.business_unit_id,
       a.version_number,
       p.party_id,
       p.organisation,
       p.title,
       p.forenames,
       p.surname,
       p.organisation_name,
       p.address_line_1,
       p.address_line_2,
       p.address_line_3,
       p.address_line_4,
       p.address_line_5,
       p.postcode,
       p.country_id,
       c.country_name,
       a.pay_by_bacs,
       r.respondent_account_id,
       r.account_number AS respondent_account_number,
       rp.party_id AS respondent_party_id,
       rp.title AS respondent_title,
       rp.forenames AS respondent_forenames,
       rp.surname AS respondent_surname,
       rp.restrict_personal_information AS respondent_restrict_personal_information
  FROM public.creditor_accounts a
  LEFT JOIN public.parties p ON p.party_id = a.minor_creditor_party_id
  LEFT JOIN public.countries c ON c.country_id = p.country_id
  LEFT JOIN public.order_terms o ON o.creditor_account_id = a.creditor_account_id
  LEFT JOIN public.respondent_accounts r ON r.respondent_account_id = o.respondent_account_id
  LEFT JOIN public.respondent_account_parties ra
    ON ra.respondent_account_id = r.respondent_account_id AND ra.association_type = 'Respondent'
  LEFT JOIN public.parties rp ON rp.party_id = ra.associated_account_id
 WHERE a.creditor_account_type = 'MN';

COMMENT ON VIEW public.v_minor_creditor_accounts_summary IS
    'PROVISIONAL BACKEND FIXTURE PO-11789: reconcile with PO-11816 before provider integration acceptance';
