-- Fictional, explicitly owned PO-11789 graph. Run the WHOLE file in one transaction with errors fatal.
-- No cascades or range deletion. Unexpected external references must abort the reset.
CREATE TABLE IF NOT EXISTS account_details_contract_fixture.minor_creditor_summary_fixture_rows (
    object_name TEXT NOT NULL,
    record_id TEXT NOT NULL,
    PRIMARY KEY (object_name, record_id)
);

CREATE TEMP TABLE minor_creditor_summary_seed_targets (
    delete_order INTEGER,
    object_name TEXT,
    key_name TEXT,
    record_id TEXT
) ON COMMIT DROP;

INSERT INTO minor_creditor_summary_seed_targets VALUES
    (1, 'order_terms', 'order_terms_id', '951701'),
    (1, 'order_terms', 'order_terms_id', '951702'),
    (1, 'order_terms', 'order_terms_id', '951703'),
    (1, 'order_terms', 'order_terms_id', '951704'),
    (1, 'order_terms', 'order_terms_id', '951705'),
    (1, 'order_terms', 'order_terms_id', '951706'),
    (1, 'order_terms', 'order_terms_id', '951707'),
    (2, 'respondent_account_parties', 'respondent_account_party_id', '951201'),
    (2, 'respondent_account_parties', 'respondent_account_party_id', '951202'),
    (2, 'respondent_account_parties', 'respondent_account_party_id', '951203'),
    (2, 'respondent_account_parties', 'respondent_account_party_id', '951204'),
    (3, 'respondent_accounts', 'respondent_account_id', '951101'),
    (3, 'respondent_accounts', 'respondent_account_id', '951102'),
    (3, 'respondent_accounts', 'respondent_account_id', '951103'),
    (4, 'creditor_accounts', 'creditor_account_id', '951001'),
    (4, 'creditor_accounts', 'creditor_account_id', '951002'),
    (4, 'creditor_accounts', 'creditor_account_id', '951003'),
    (4, 'creditor_accounts', 'creditor_account_id', '951004'),
    (4, 'creditor_accounts', 'creditor_account_id', '951005'),
    (4, 'creditor_accounts', 'creditor_account_id', '951006'),
    (4, 'creditor_accounts', 'creditor_account_id', '951007'),
    (4, 'creditor_accounts', 'creditor_account_id', '951008'),
    (5, 'parties', 'party_id', '951011'),
    (5, 'parties', 'party_id', '951012'),
    (5, 'parties', 'party_id', '951013'),
    (5, 'parties', 'party_id', '951014'),
    (5, 'parties', 'party_id', '951015'),
    (5, 'parties', 'party_id', '951016'),
    (5, 'parties', 'party_id', '951017'),
    (5, 'parties', 'party_id', '951018'),
    (5, 'parties', 'party_id', '951111'),
    (5, 'parties', 'party_id', '951112'),
    (5, 'parties', 'party_id', '951113'),
    (6, 'maintenance_applications', 'application_id', '31114'),
    (7, 'countries', 'country_id', '951901'),
    (7, 'countries', 'country_id', '951902'),
    (8, 'results', 'result_id', 'MCSUM'),
    (9, 'business_units', 'business_unit_id', '31114'),
    (9, 'business_units', 'business_unit_id', '31115');

-- These locks protect fixture ownership checks/reset only; they are not part of API reads.
LOCK TABLE public.order_terms, public.respondent_account_parties, public.respondent_accounts,
    public.creditor_accounts, public.parties, public.maintenance_applications, public.countries,
    public.results, public.business_units,
    account_details_contract_fixture.minor_creditor_summary_fixture_rows IN SHARE ROW EXCLUSIVE MODE;

DO $fixture$
DECLARE
    target RECORD;
    row_exists BOOLEAN;
BEGIN
    FOR target IN SELECT * FROM minor_creditor_summary_seed_targets LOOP
        EXECUTE format('SELECT EXISTS (SELECT 1 FROM public.%I WHERE %I::text = $1)',
            target.object_name, target.key_name) INTO row_exists USING target.record_id;
        IF row_exists AND NOT EXISTS (
            SELECT 1 FROM account_details_contract_fixture.minor_creditor_summary_fixture_rows owned
             WHERE owned.object_name = target.object_name AND owned.record_id = target.record_id
        ) THEN
            RAISE EXCEPTION 'PO-11789 preparation refused an unowned fixture ID';
        END IF;
    END LOOP;

    -- associated_account_id is polymorphic and has no target FK. Protect links outside this fixture explicitly.
    IF EXISTS (
        SELECT 1
          FROM public.respondent_account_parties association
          JOIN minor_creditor_summary_seed_targets fixture_target
            ON association.associated_account_id::text = fixture_target.record_id
           AND ((association.association_type = 'Respondent' AND fixture_target.object_name = 'parties')
             OR (association.association_type = 'Applicant' AND fixture_target.object_name = 'creditor_accounts'))
         WHERE NOT EXISTS (
             SELECT 1 FROM minor_creditor_summary_seed_targets owned_link
              WHERE owned_link.object_name = 'respondent_account_parties'
                AND owned_link.record_id = association.respondent_account_party_id::text
         )
    ) THEN
        RAISE EXCEPTION 'PO-11789 preparation refused an unowned fixture reference';
    END IF;

    FOR target IN SELECT * FROM minor_creditor_summary_seed_targets ORDER BY delete_order LOOP
        IF target.object_name <> 'business_units' THEN
            EXECUTE format('DELETE FROM public.%I WHERE %I::text = $1', target.object_name, target.key_name)
                USING target.record_id;
        END IF;
    END LOOP;
END;
$fixture$;

INSERT INTO public.business_units
    (business_unit_id, business_unit_code, business_unit_name, business_unit_type, opal_domain, welsh_language)
VALUES (31114, 'MCS1', 'Example Creditor Summary Unit', 'Accounting Division', 'MAINTENANCE', FALSE),
       (31115, 'MCS2', 'Other Creditor Summary Unit', 'Accounting Division', 'MAINTENANCE', FALSE)
ON CONFLICT (business_unit_id) DO UPDATE
    SET business_unit_code = EXCLUDED.business_unit_code,
        business_unit_name = EXCLUDED.business_unit_name;

INSERT INTO public.countries (country_id, cjs_code, country_name, date_used_from, active)
VALUES (951901, 32114, 'United Kingdom', DATE '2026-01-01', TRUE),
       (951902, 32115, 'France', DATE '2026-01-01', TRUE);

INSERT INTO public.maintenance_applications
    (application_id, application_code, application_title, application_group, active, date_used_from)
VALUES (31114, 'MCSUM', 'Example creditor summary application', 'Example', TRUE, DATE '2026-01-01');

INSERT INTO public.results
    (result_id, result_title, order_term, enforcement_result, case_result, active, order_accruing,
     requires_creditor, enforcement_hold, requires_enforcer, generates_hearing, generates_warrant,
     lists_monies, requires_employment_data, allow_additional_action, enf_next_permitted_actions,
     manual_enforcement, auto_enforcement)
VALUES ('MCSUM', 'Example maintenance order', TRUE, FALSE, FALSE, TRUE, TRUE,
        TRUE, FALSE, FALSE, FALSE, FALSE, TRUE, FALSE, FALSE, '', FALSE, FALSE);

INSERT INTO public.parties
    (party_id, organisation, title, forenames, surname, organisation_name, address_line_1, address_line_2,
     postcode, country_id, restrict_personal_information, restriction_reason, email_1, account_type)
SELECT fixture.id, fixture.organisation, fixture.title, fixture.forenames, fixture.surname,
       fixture.organisation_name,
       CASE WHEN fixture.organisation THEN '24 rue des Lilas' ELSE '12 Orchard Way' END,
       CASE WHEN fixture.organisation THEN 'Lyon' ELSE 'Cambridge' END,
       CASE WHEN fixture.organisation THEN '69003' ELSE 'CB2 1AB' END,
       CASE WHEN fixture.organisation THEN 951902 ELSE 951901 END,
       fixture.restricted, 'SYNTHETIC_PRIVATE_REASON', 'synthetic@example.invalid',
       fixture.account_type::public.t_party_account_type_enum
  FROM (VALUES
      (951011, FALSE, 'Mrs', 'Helen', 'Carter', NULL, TRUE, 'Minor Creditor'),
      (951012, TRUE, NULL, NULL, NULL, 'Meridian Support Foundation', FALSE, 'Minor Creditor'),
      (951013, FALSE, 'Mr', 'Samuel', 'Bennett', NULL, FALSE, 'Minor Creditor'),
      (951014, TRUE, NULL, NULL, NULL, 'Orchard Family Trust', FALSE, 'Minor Creditor'),
      (951015, FALSE, 'Mr', 'Peter', 'Walsh', NULL, FALSE, 'Minor Creditor'),
      (951016, FALSE, 'Mrs', 'Emma', 'Clarke', NULL, FALSE, 'Minor Creditor'),
      (951017, FALSE, 'Ms', 'Rachel', 'Collins', NULL, FALSE, 'Minor Creditor'),
      (951018, FALSE, 'Mr', 'James', 'Turner', NULL, FALSE, 'Minor Creditor'),
      (951111, FALSE, 'Mr', 'Daniel', 'Hayes', NULL, FALSE, 'Respondent'),
      (951112, FALSE, 'Ms', 'Laura', 'Evans', NULL, TRUE, 'Respondent'),
      (951113, FALSE, 'Mr', 'Michael', 'Reed', NULL, FALSE, 'Respondent')
  ) fixture(id, organisation, title, forenames, surname, organisation_name, restricted, account_type);

INSERT INTO public.creditor_accounts
    (creditor_account_id, business_unit_id, account_number, creditor_account_type, minor_creditor_party_id,
     from_suspense, hold_payout, pay_by_bacs, version_number)
SELECT fixture.id, fixture.bu, fixture.account_number, fixture.account_type::public.t_creditor_account_type_enum,
       fixture.party_id, FALSE, fixture.hold, fixture.bacs, 7
  FROM (VALUES
      (951001, 31114, '26000201A', 'MN', 951011, TRUE, TRUE),
      (951002, 31114, '26000202B', 'MN', 951012, TRUE, FALSE),
      (951003, 31114, '26000203C', 'MN', 951013, FALSE, FALSE),
      (951004, 31114, '26000204D', 'MN', 951014, FALSE, FALSE),
      (951005, 31114, '26000205E', 'MJ', 951015, FALSE, FALSE),
      (951006, 31115, '26000206F', 'MN', 951016, FALSE, FALSE),
      (951007, 31114, '26000207G', 'MN', 951017, FALSE, TRUE),
      (951008, 31114, '26000208H', 'MN', 951018, FALSE, FALSE)
  ) fixture(id, bu, account_number, account_type, party_id, hold, bacs);

INSERT INTO public.respondent_accounts
    (respondent_account_id, business_unit_id, account_number, application_id, account_balance, orders_balance,
     orders_amount, payment_period, total_arrears, account_status, last_movement_date, date_arrears_last_updated,
     allow_cheques, cheque_clearance_period, credit_trans_clearance_period, casefile_type,
     interest_flag, indexation, payment_arrangement, version_number)
SELECT fixture.id, 31114, fixture.account_number, 31114, 0, 0, 0, 'Monthly', 0, 'L',
       TIMESTAMP '2026-12-01 12:00:00', TIMESTAMP '2026-12-01 12:00:00', FALSE, 0, 0,
       'REMO In', FALSE, 'None', 'Court', 11
  FROM (VALUES (951101, '26000101A'), (951102, '26000102B'), (951103, '26000103C'))
       fixture(id, account_number);

INSERT INTO public.respondent_account_parties
    (respondent_account_party_id, respondent_account_id, associated_account_id, association_type)
VALUES (951201, 951101, 951111, 'Respondent'),
       (951202, 951102, 951112, 'Respondent'),
       (951203, 951103, 951113, 'Respondent'),
       (951204, 951101, 951001, 'Applicant');

-- Repeated orders on 951007 are valid; 951008 deliberately violates the creation-flow invariant.
INSERT INTO public.order_terms
    (order_terms_id, respondent_account_id, creditor_account_id, result_id, posted_date,
     imposed_date, imposed_amount, completed)
SELECT fixture.id, fixture.respondent_id, fixture.creditor_id, 'MCSUM',
       TIMESTAMP '2026-12-01 12:00:00', TIMESTAMP '2026-12-01 12:00:00', 100.00, FALSE
  FROM (VALUES (951701, 951101, 951001), (951702, 951101, 951002),
               (951703, 951101, 951007), (951704, 951101, 951007),
               (951705, 951101, 951008), (951706, 951102, 951008), (951707, 951103, 951008))
       fixture(id, respondent_id, creditor_id);

-- Publish ownership last, atomically with the graph.
INSERT INTO account_details_contract_fixture.minor_creditor_summary_fixture_rows (object_name, record_id)
SELECT object_name, record_id FROM minor_creditor_summary_seed_targets
ON CONFLICT DO NOTHING;
