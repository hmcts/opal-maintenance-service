-- Fictional, narrowly owned PO-11788 data. Apply transactionally to disposable/local isolated databases only.
-- Do not cascade: unexpected references must fail rather than removing somebody else's records.

-- Register fixture record ownership separately from view ownership. A first-install collision
-- must fail before any DELETE; repeat preparation may reset only previously registered IDs.
CREATE TABLE IF NOT EXISTS account_details_contract_fixture.minor_creditor_header_fixture_rows (
    object_name TEXT   NOT NULL,
    record_id   BIGINT NOT NULL,
    PRIMARY KEY (object_name, record_id)
);

CREATE TEMP TABLE minor_creditor_header_seed_targets (
    schema_name TEXT,
    object_name TEXT,
    key_name    TEXT,
    record_id   BIGINT
) ON COMMIT DROP;

INSERT INTO minor_creditor_header_seed_targets (schema_name, object_name, key_name, record_id)
VALUES
    ('account_details_contract_fixture', 'minor_creditor_payments', 'payment_id', 940701),
    ('account_details_contract_fixture', 'minor_creditor_payments', 'payment_id', 940702),
    ('account_details_contract_fixture', 'minor_creditor_payments', 'payment_id', 940703),
    ('account_details_contract_fixture', 'minor_creditor_payments', 'payment_id', 940704),
    ('account_details_contract_fixture', 'minor_creditor_payments', 'payment_id', 940705),
    ('account_details_contract_fixture', 'minor_creditor_payments', 'payment_id', 940706),
    ('account_details_contract_fixture', 'minor_creditor_payments', 'payment_id', 940707),
    ('account_details_contract_fixture', 'minor_creditor_payments', 'payment_id', 940708),
    ('public', 'respondent_account_parties', 'respondent_account_party_id', 940201),
    ('public', 'respondent_account_parties', 'respondent_account_party_id', 940202),
    ('public', 'respondent_accounts', 'respondent_account_id', 940101),
    ('public', 'creditor_accounts', 'creditor_account_id', 940001),
    ('public', 'creditor_accounts', 'creditor_account_id', 940002),
    ('public', 'creditor_accounts', 'creditor_account_id', 940003),
    ('public', 'creditor_accounts', 'creditor_account_id', 940004),
    ('public', 'creditor_accounts', 'creditor_account_id', 940005),
    ('public', 'creditor_accounts', 'creditor_account_id', 940006),
    ('public', 'parties', 'party_id', 940011),
    ('public', 'parties', 'party_id', 940012),
    ('public', 'parties', 'party_id', 940013),
    ('public', 'parties', 'party_id', 940014),
    ('public', 'parties', 'party_id', 940015),
    ('public', 'parties', 'party_id', 940016),
    ('public', 'parties', 'party_id', 940111),
    ('public', 'maintenance_applications', 'application_id', 31004),
    ('public', 'business_units', 'business_unit_id', 31004),
    ('public', 'business_units', 'business_unit_id', 31005),
    ('public', 'countries', 'country_id', 940901);

-- This is opt-in test setup, not a service read. Block concurrent writes while ownership
-- is checked and the small fixture set is reset in the caller's single transaction.
LOCK TABLE public.business_units, public.countries, public.maintenance_applications,
    public.parties, public.creditor_accounts, public.respondent_accounts, public.respondent_account_parties,
    account_details_contract_fixture.minor_creditor_payments,
    account_details_contract_fixture.minor_creditor_header_fixture_rows IN SHARE ROW EXCLUSIVE MODE;

DO $fixture$
DECLARE
    target RECORD;
    row_exists BOOLEAN;
BEGIN
    FOR target IN SELECT * FROM minor_creditor_header_seed_targets LOOP
        EXECUTE format('SELECT EXISTS (SELECT 1 FROM %I.%I WHERE %I = $1)',
            target.schema_name, target.object_name, target.key_name)
            INTO row_exists USING target.record_id;
        IF row_exists AND NOT EXISTS (
            SELECT 1 FROM account_details_contract_fixture.minor_creditor_header_fixture_rows owned
             WHERE owned.object_name = target.object_name AND owned.record_id = target.record_id
        ) THEN
            RAISE EXCEPTION 'PO-11788 preparation refused an unowned fixture ID';
        END IF;
    END LOOP;
END;
$fixture$;

DELETE FROM account_details_contract_fixture.minor_creditor_payments
 WHERE payment_id BETWEEN 940701 AND 940708;
DELETE FROM public.respondent_account_parties WHERE respondent_account_party_id IN (940201, 940202);
DELETE FROM public.respondent_accounts WHERE respondent_account_id = 940101;
DELETE FROM public.creditor_accounts
 WHERE creditor_account_id BETWEEN 940001 AND 940006;
DELETE FROM public.parties
 WHERE party_id BETWEEN 940011 AND 940016 OR party_id = 940111;
DELETE FROM public.maintenance_applications WHERE application_id = 31004;
DELETE FROM public.business_units WHERE business_unit_id IN (31004, 31005);
DELETE FROM public.countries WHERE country_id = 940901;

INSERT INTO public.business_units (
    business_unit_id,
    business_unit_code,
    business_unit_name,
    business_unit_type,
    opal_domain,
    welsh_language
)
SELECT fixture.id,
       fixture.code,
       fixture.name,
       'Accounting Division'::public.t_business_unit_type_enum,
       'MAINTENANCE',
       FALSE
  FROM (VALUES
      (31004, 'MC01', 'Example Minor Creditor Unit'),
      (31005, 'MC02', 'Other Minor Creditor Unit')
  ) fixture(id, code, name);

INSERT INTO public.countries (
    country_id,
    cjs_code,
    country_name,
    date_used_from,
    active
) VALUES (
    940901,
    31009,
    'Exampleland',
    DATE '2026-01-01',
    TRUE
);

INSERT INTO public.maintenance_applications (
    application_id,
    application_code,
    application_title,
    application_group,
    active,
    date_used_from
) VALUES (
    31004,
    'MCHEAD',
    'Example Minor Creditor application',
    'Example',
    TRUE,
    DATE '2026-01-01'
);

INSERT INTO public.parties (
    party_id,
    organisation,
    title,
    forenames,
    surname,
    organisation_name,
    address_line_1,
    country_id,
    restrict_personal_information,
    account_type
)
SELECT fixture.id,
       fixture.organisation,
       fixture.title,
       fixture.forenames,
       fixture.surname,
       fixture.organisation_name,
       'Example House',
       940901,
       FALSE,
       fixture.account_type::public.t_party_account_type_enum
  FROM (VALUES
      (940011, FALSE, 'Ms', 'Sarah', 'Walker', NULL, 'Minor Creditor'),
      (940012, TRUE, NULL, NULL, NULL, 'Meridian Support Foundation', 'Minor Creditor'),
      (940013, FALSE, 'Mr', 'Ben', 'Williams', NULL, 'Minor Creditor'),
      (940014, FALSE, 'Ms', 'Helen', 'Carter', NULL, 'Minor Creditor'),
      (940015, FALSE, 'Mr', 'Daniel', 'Hughes', NULL, 'Minor Creditor'),
      (940016, FALSE, 'Ms', 'Tara', 'Evans', NULL, 'Minor Creditor'),
      (940111, FALSE, 'Mr', 'David', 'Walker', NULL, 'Respondent')
  ) fixture(id, organisation, title, forenames, surname, organisation_name, account_type);

INSERT INTO public.creditor_accounts (
    creditor_account_id,
    business_unit_id,
    account_number,
    creditor_account_type,
    minor_creditor_party_id,
    from_suspense,
    hold_payout,
    pay_by_bacs,
    version_number
)
SELECT fixture.id,
       fixture.business_unit_id,
       fixture.account_number,
       fixture.account_type::public.t_creditor_account_type_enum,
       fixture.party_id,
       FALSE,
       fixture.hold_payout,
       FALSE,
       7
  FROM (VALUES
      (940001, 31004, '26000001D', 'MN', 940011, FALSE),
      (940002, 31004, '26000002E', 'MN', 940012, TRUE),
      (940003, 31004, '26000003F', 'MN', 940013, FALSE),
      (940004, 31004, '26000004G', 'MN', 940014, FALSE),
      (940005, 31004, '26000005H', 'MJ', 940015, FALSE),
      (940006, 31005, '26000006J', 'MN', 940016, FALSE)
  ) fixture(id, business_unit_id, account_number, account_type, party_id, hold_payout);

-- The non-MN decoy deliberately retains a matching party link: the type filter must still exclude it.
INSERT INTO account_details_contract_fixture.minor_creditor_payments (
    payment_id,
    creditor_account_id,
    amount,
    payment_processed,
    transaction_date
) VALUES (
    940701,
    940001,
    100.10,
    FALSE,
    DATE '2024-01-01'
), (
    940702,
    940001,
    25.25,
    FALSE,
    DATE '2026-12-01'
), (
    940703,
    940001,
    999.99,
    TRUE,
    DATE '2026-12-02'
), (
    940704,
    940001,
    777.77,
    NULL,
    DATE '2026-12-03'
), (
    940705,
    940003,
    43.21,
    FALSE,
    DATE '2026-12-01'
), (
    940706,
    940002,
    8.50,
    TRUE,
    DATE '2026-12-01'
), (
    940707,
    940002,
    9.50,
    NULL,
    DATE '2026-12-01'
), (
    940708,
    940006,
    6.15,
    FALSE,
    DATE '2026-12-01'
);

INSERT INTO public.respondent_accounts (
    respondent_account_id,
    business_unit_id,
    account_number,
    application_id,
    account_balance,
    orders_balance,
    orders_amount,
    payment_period,
    total_arrears,
    account_status,
    last_movement_date,
    date_arrears_last_updated,
    allow_cheques,
    cheque_clearance_period,
    credit_trans_clearance_period,
    casefile_type,
    interest_flag,
    indexation,
    payment_arrangement,
    version_number
) VALUES (
    940101,
    31004,
    '26000999Z',
    31004,
    0,
    0,
    0,
    'Monthly',
    0,
    'L',
    TIMESTAMP '2026-12-01 12:00:00',
    TIMESTAMP '2026-12-01 12:00:00',
    FALSE,
    0,
    0,
    'REMO In',
    FALSE,
    'None',
    'Court',
    7
);

INSERT INTO public.respondent_account_parties (
    respondent_account_party_id,
    respondent_account_id,
    associated_account_id,
    association_type
) VALUES (
    940201,
    940101,
    940001,
    'Applicant'
), (
    940202,
    940101,
    940111,
    'Respondent'
);

-- Publish ownership only after every fixture INSERT succeeds, in the same transaction.
INSERT INTO account_details_contract_fixture.minor_creditor_header_fixture_rows (object_name, record_id)
SELECT object_name,
       record_id
  FROM minor_creditor_header_seed_targets
ON CONFLICT DO NOTHING;
