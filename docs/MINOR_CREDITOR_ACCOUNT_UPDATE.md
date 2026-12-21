# Update Minor Creditor Account

## References and scope

[PO-11792](https://hmcts.atlassian.net/browse/PO-11792),
[Account Details TDIA](https://hmcts.atlassian.net/wiki/spaces/PO/pages/271486078),
[logical operation](https://hmcts.atlassian.net/wiki/spaces/PO/pages/353011056),
and [Logging Service LLD](https://hmcts.atlassian.net/wiki/spaces/PO/pages/271483172).
This implementation-derived supplement is a local Service LLD draft; it does
not establish publication to the external Maintenance Service LLD.

`PATCH /minor-creditor-accounts/{creditorAccountId}` edits an existing MN
creditor through one complete `minor_creditor_details` form. It returns the
saved `MinorCreditorAccountDetailsResponse`, string IDs/version and quoted
creditor version ETag. It uses the existing GET response mapper and validator,
without invoking GET authorisation or Consultation logging.

## Request and permissions

The OpenAPI source is `src/main/resources/openapi/MinorCreditorAccount.yaml`.
Generated request: `MinorCreditorAccountUpdateRequest`. `party_id` must match
the stored creditor Party; path IDs must be positive signed 64-bit values.
`If-Match` is required, containing one quoted nonnegative decimal version.
Unknown or non-MN targets return 404. A stale version returns 409, including
an otherwise unchanged form.

The authenticated caller needs Account Maintenance (7) in the account's stored
owning Maintenance Business Unit. Search and View Accounts is not required.
Bank viewing is independent and controls response visibility only. Account
Maintenance authorises explicit bank changes even when the result is redacted.
The existing optional `OPAL_RM_BANK_VIEW_PERMISSION_ID` binding is unset by
default; this safely withholds nested banking. Its actual RM permission ID and
grants require upstream confirmation; synthetic test IDs and the explicitly
labelled local surrogate 11 do not establish that delivery.

The approved request decisions are:

- Every editable property in an included section is present. Optional text is
  explicitly null to clear; empty strings and missing properties are invalid.
  Inactive individual/organisation and UK/non-UK objects are explicitly null.
- The complete banking group may be omitted when banking is withheld. This
  preserves all stored bank columns/JSON and `pay_by_bacs`. Explicit null for
  the whole group is invalid. A visible-bank form must include the group.
- A no-change save validates identity, permissions, version and form, then
  returns 200 with the existing version. An intervening committed save detected
  by the response projection returns 409. It changes no timestamp, amendment
  or processing log. Hyphenated UK sort codes compare as six digits; legacy
  optional empty strings compare as null, and non-UK JSON ordering is ignored. An unchanged active non-UK branch also
  preserves inactive legacy UK values and the payment flag.

Ordinary MN creditors can change individual/organisation type, clearing the
obsolete name branch. A creditor with an Applicant association cannot convert;
same-type edits are allowed. The association compares the Applicant's
`associated_account_id` with the creditor account ID, not its Party ID.
DOB, contact, aliases, restrictions and other out-of-form values are preserved.
PostgreSQL-unrepresentable NUL text is rejected before audit. Country choices newly supplied by the caller must exist; unchanged references
rely on the database FK. Unicode lengths use code points; address line 1 is
limited to the migrated 35 characters.

## Persistence, audit and concurrency

The controller delegates to a nontransactional coordinator, then a transactional
updater. It fetches the existing MN creditor and its Party as a managed JPA
graph. The same creditor version governs Minor Creditor and Applicant edits;
there is no separate Party version, second entity mapping, pessimistic lock
service or Hibernate `@Version` increment.

1. Load the MN graph, authorise its stored owner, check If-Match and validate
   submitted identity, Applicant conversion and country selection.
2. Compare effective editable values. Return immediately for no change.
3. Call audit initialise on the transaction's connection. Apply only changed
   Party/banking sections and their own entity timestamps; flush managed writes.
4. Call audit finalise, recording item-level old/new values and authenticated
   Business Unit user, function `ACCOUNT_DETAILS`. Conditionally increment
   `creditor_accounts.version_number` where it still equals If-Match.
5. Prepare and validate the saved authorised response, then queue the metadata
   event. Any error, failed version comparison or commit rolls back the complete
   data/history/version operation; the listener runs only after commit.

A concurrent writer can block on ordinary PostgreSQL row writes. The losing
conditional increment rolls back every preceding write/history row and returns
409. Real two-session integration tests cover two Minor requests and a shared
Applicant consumer transaction. The latter proves the root-token contract; it
is not a test of an unavailable Applicant PATCH endpoint. Audit failures are
classified outside the failed transaction using only the root version: a proven
competing commit returns 409; otherwise the original safe audit failure stays
500. A failed classification does not manufacture a conflict.

Bank transitions atomically clear the obsolete branch. UK sets `pay_by_bacs`
true; non-UK/None sets false. Unchanged or withheld banking preserves its flag.
Non-UK edits replace the seven supported properties while retaining unrelated
stored JSON properties. Timestamps use the injected server Clock in UTC, only
on actually changed entities. The provisional procedure uses its own database
UTC clock for amendment time; exact equality with entity/event time is neither
required nor asserted.

## Provisional audit provider and DB delivery

No Flyway migration changes. Production schema/views/procedures remain owned
by DB delivery: PO-11810, PO-11799, PO-11798, PO-11819 and PO-11782. Deployment
must provide the compatible routines/catalogue before enabling writes. The
versioned test-only provider is `src/dbUnitTest/respondent_account_audit_fixture.sql`;
it is excluded from the application jar. It supports the earlier Respondent
contract and this creditor contract. Marker version 3 upgrades only recognised
version 2 or an empty provider; unknown/partial providers are refused. Existing
amendments, unrelated catalogue rows and table OIDs are preserved. Never apply
it to production or replace the DB team's migrations with this fixture.

### p_audit_initialise

`public.p_audit_initialise(IN p_associated_record_id bigint,
IN p_associated_record_type public.t_associated_record_type_enum)`; no defaults,
OUT parameters or return value. Creditor input uses `creditor_accounts`, one
existing MN account and its linked Party through `v_audit_creditor_accounts`.
The routine replaces this session's stale `pg_temp.temp_creditor_account_amendment_list`
and captures the before-image with ON COMMIT DROP. It changes no persistent
account/history records. The pre-existing Respondent branch remains supported.

### p_audit_finalise

`public.p_audit_finalise(IN p_associated_record_id bigint,
IN p_associated_record_type public.t_associated_record_type_enum,
IN p_business_unit_id smallint, IN p_amended_by varchar,
IN p_function_code varchar)`; no defaults, OUT parameters or return value.
For this caller, function code is ACCOUNT_DETAILS and amended_by is the
BU-user identifier (maximum 20 characters). It compares the before-image with
the current audit view, inserts one `amendments` row per effective changed item
and drops the temporary snapshot. No-change comparison inserts zero rows.
Codes 1/5–11 cover type/name/address/country and 42–53 bank selection/items.
Country amendments store display names; optional null/empty are equivalent.
`amendment_fields`, `amendments`, its sequence, creditor/Party/country tables,
audit view and record-type enum are dependencies. Unsupported/missing targets,
missing snapshot or required catalogue mappings raise exceptions. Native
SQLSTATE/diagnostics are retained by the SQL common handler, not sanitised there.

Both procedures perform no commit/rollback or run-status update. Caller Java
owns the complete transaction. The Java audit adapter removes sensitive causes
and translates timeout/unavailability into 408/503. Other audit failures use safe
500 Problem JSON. Persistence wrappers preserve safe failure category/SQLSTATE
without personal SQL values; no name/address/bank/old-new payload is logged.

Performance evidence is bounded fixture execution, not a production benchmark:
one managed root/Party graph, one snapshot, item comparison/inserts, one root
conditional update and one saved projection. No retries or full-account scan
is introduced in Java. Ordinary row contention can wait/fail. Owning pgTAP
suites test snapshot replacement, item history, native failure and real-session
isolation; the full two-profile/framework run is recorded in private evidence.
Each routine uses the ordered workflow above rather than a separate diagram:
no internal loop/retry graph is needed beyond its bounded field comparison;
this document is an application supplement to a provisional test provider, not
the DB team's published routine LLD.

## Alteration and feature flag

Effective edits affecting an individual queue one immutable deduplicated Party
set. Individual-to-organisation conversion includes the former individual;
organisation-only edits produce no individual call. Bank values belong to the
creditor row and use its linked Party: no independently invented holder identity.

After commit, one `personalDataAccessLogAsync` call has business identifier
`Amend Minor Creditor Details`, category ALTERATION, creator OPAL_USER_ID,
individual RM_PARTY_ID, server UTC time and request IP. Names, addresses,
banking and amendment values are absent. Invalid/denied/no-change/failed or
rolled-back requests produce zero successful Alterations. A false or thrown
publication outcome logs operation metadata only and does not replay the save
or change its successful result; delivery retries are not implemented here.

`release-1c-rm-account-details` is evaluated once at the controller boundary.
True permits processing. False/unavailable uses the existing false default:
404 Feature Disabled before business reads, changes or logging.

## Verification and rollout

HTTP tests cover saved/withheld/visible forms, presence/null/empty rules,
conversions, Applicant preservation, authorisation, feature variants, large
IDs, 400/401/403/404/406/408/409/415/500/503 and safe diagnostics. Transaction
tests cover changed-entity timestamps, no-change, failure at capture/flush/
finalise/response, next-transaction recovery and commit/rollback publication.
No other API's response contract is changed by this feature.

Private manual guide and actual command/results/AC matrix live under
`am/tickets/PO-11792`; the reusable API collection lives under `am/postman`.
Production provider delivery, canonical bank permission/grants, external LLD
publication, CI, QA and human review are separate unverified steps. Keep the
flag disabled until provider compatibility is accepted. Roll back the service
or disable the flag to stop writes; preserve committed amendments and use the
owning DB team's recovery procedure. This branch adds no runtime dependency,
secret, schema migration or automatic fixture installation.
