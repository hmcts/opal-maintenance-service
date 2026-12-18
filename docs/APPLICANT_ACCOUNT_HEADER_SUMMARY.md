# Applicant account header summary — PO-11778

`GET /applicant-accounts/{applicantAccountId}/header-summary` returns the minimal
header for the Applicant creditor account. The path identifier is an ASCII
digit-only String in canonical positive decimal form, without leading zeros,
and cannot exceed `9223372036854775807`. No body or Respondent query parameter
is defined. Existing Applicant Details and At a Glance contracts are unchanged.

## Response and mappings

The response owns its projections in `ApplicantAccount.yaml`; bundled/generated
names start with `ApplicantAccountHeader`. All objects reject additional
properties. Inapplicable properties are absent, rather than JSON null.

| Response field | Source / behavior |
| --- | --- |
| `applicant_account_id` | Requested `creditor_accounts.creditor_account_id`, returned as String |
| `respondent_account_id` | Stored Applicant association's Respondent ID, as String |
| `applicant_account_party_id` | Applicant association primary key, as String |
| `party_id` | `creditor_accounts.minor_creditor_party_id`, as String |
| `applicant_account_number` | Creditor account `account_number`, as String |
| `business_unit_id` | Creditor owning Business Unit, integer 1–32767 |
| `version` | Non-negative creditor `version_number`, also returned as quoted ETag |
| `account_status_reference` | Linked Respondent status: `L`/`Live` or `C`/`Completed` |
| `party_details` | Organisation Boolean and exactly one applicable name branch |
| `is_creditor` | Any matching order term for this Respondent and creditor |
| `has_outstanding_case_hearing` | Always false; no hearing query |
| `awaiting_payout` | Eligible creditor only: all-date FALSE-only unprocessed sum |
| `payment_hold` | Eligible creditor only: stored `hold_payout` Boolean |

Name branches are `individual_details` with required `surname` and
optional `title`/`forenames` (stored null values are omitted), or
`organisation_details` with required `organisation_name`.
A null stored organisation flag denotes an individual, consistent with the
Account object definition. No address, contact, banking, restriction,
birth-date, foreign-authority-reference or nested party identifier is returned.

Example individual creditor response (synthetic values):

```json
{
  "applicant_account_id": "3",
  "respondent_account_id": "101",
  "applicant_account_party_id": "2",
  "party_id": "4",
  "applicant_account_number": "SYNTH-A",
  "business_unit_id": 1,
  "version": 7,
  "account_status_reference": {
    "account_status_code": "L",
    "account_status_display_name": "Live"
  },
  "party_details": {
    "organisation": false,
    "individual_details": {"forenames": "Synthetic", "surname": "Applicant"}
  },
  "is_creditor": true,
  "has_outstanding_case_hearing": false,
  "awaiting_payout": 12.75,
  "payment_hold": true
}
```

The ETag for this example is `"7"`. A non-creditor response omits both
`awaiting_payout` and `payment_hold` completely.

## Lookup, payout and errors

The repository selects `respondent_account_parties.associated_account_id` equal
to the requested creditor ID with `association_type = 'Applicant'`. It preserves
association identity and exposes at most two matches so the service can reject
ambiguity. A separate creditor-account existence marker distinguishes a missing
account (404) from a malformed projection for an existing account (500). Left-joining the view prevents an invalid association disappearing
and allowing an arbitrary remaining account to be returned. The Respondent
status is joined in the same SQL statement, within a read-only transaction.

The PO-11806 view owns eligibility and arithmetic. Expired/completed terms count.
Sum `transaction_amount` for that creditor account only when
`payment_processed IS FALSE`; TRUE and NULL markers do not qualify. There is no
date filter. Multiple qualifying terms must not multiply transactions. An empty
eligible set returns zero. Negative sums or invalid precision fail safely; Java
does not clamp or round them to fit the response contract.

The existing `release-1c-rm-account-details` integration uses false fallback and
returns Feature Disabled 404 before account processing. Search and View Accounts
in at least one Business Unit is required; banking permission is irrelevant to
this name-only operation. No new flag, environment variable or dependency is
introduced.

| Condition | HTTP result |
| --- | --- |
| Invalid path identifier | 400, safe constraint-violation Problem JSON |
| Unauthenticated | 401 |
| Missing view permission | 403 |
| Missing Applicant association/account | 404, existing Applicant-not-found problem |
| Disabled/unavailable release flag | 404, existing Feature Disabled problem |
| Conflicting associations / invalid stored representation | 500, generic internal-server-error problem |
| Database unavailable / transaction acquisition failure | 503, existing database-unavailable problem |

Errors use shared Problem JSON and do not return the account representation or a
success ETag. Stored values, supplied invalid identifiers and parser/transport
exception payloads must not enter diagnostics.

## Database delivery dependency

The consumer targets the actual PO-11806 view contract inspected at local
remote-tracking revision `9e8ec06f84398aad606a3a297fb5f2fceb5a2d63`:
`src/main/resources/db/migration/ddl/V1_81__create_v_applicant_accounts_header.sql`.
It consumes Applicant/Respondent/relationship/party IDs, account number, owning
Business Unit, creditor version, organisation/name columns, eligibility,
awaiting payout and stored hold. Respondent status is read from
`respondent_accounts` because that view does not expose it.

The view migration is separately owned and is not included in this change.
Deploy compatible PO-11806 and prerequisite schema before using the endpoint;
no production placeholder or mock adapter is installed. The inspected
remote-tracking revision is source evidence, not proof of deployment or latest
remote state. No Git pull, merge or push was performed.

Real repository tests use migration-produced objects and synthetic data only.
When PO-11806 is absent, they explicitly skip with a prerequisite message; such
skips are unmet consumer verification, not passing database evidence.
Transaction population/backfill remains a separate dependency: fixture sums do
not establish financial accuracy/completeness of deployed populated accounts.

## Personal-data logging and delivery limits

The caller deferred GAP-003. Header logging and Logging Service provider changes
are therefore excluded from this implementation; this is not a waiver of the
original ticket's PDPO requirements. Existing endpoint logging is unchanged.
Original AC6 and logging clauses of AC4–AC5/AC9–AC10 remain unresolved; absence
of an event in this implementation is not evidence that the full logging
contract has been delivered. GAP-004 external common-contract/test-guide
conformance and GAP-005 populated-account evidence also remain outstanding.

## Acceptance and verification

| Criteria | Verification owner / evidence |
| --- | --- |
| AC1 | Header schema, generated-model serialization, mapper, service and HTTP tests; real repository suite for underlying values |
| AC2 | Repository and service tests for distinct/missing/conflicting associations |
| AC3 | False-only schema and response assertions; repository has no hearing lookup |
| AC4–AC5 | HTTP permission/flag tests with no repository access; logging obligations remain deferred |
| AC6 | HTTP DB/transaction-unavailable 503 tests; PDPO portion remains unmet |
| AC7–AC8 | Current repository error/generation behavior covered; external conformance unverified |
| AC9 | This local operation/LLD draft; external Maintenance Service LLD publication not claimed; logging map deferred |
| AC10 | Unit/HTTP/repository suites; exact execution and missing prerequisites recorded in local execution ledger |

Required commands are `./gradlew processResources`,
`./gradlew openApiGenerate compileJava --no-daemon`, focused Applicant unit and
integration suites, `./gradlew checkTestJiraAnnotations` and
`./gradlew build --no-daemon`. Bundled, packaged and generated output must be
inspected. Docker is needed for Testcontainers and database suites; functional
and smoke tests need a suitable running service. Exact run results belong to
the execution handoff; command listings here are not successful-run claims.

This document is a local service LLD draft, not verified external publication.
The original ticket is Not Agent Complete while its applicable logging,
external conformance and required financial-data evidence remain unmet.

### Verification record — 17 December 2026

Java 21 and PostgreSQL 17 were used. No files were committed.

- `./gradlew test --no-daemon`: clean pre-change baseline passed.
- `./gradlew test --tests '*ApplicantAccountHeaderResponseContractTest' --no-daemon`:
  missing-schema RED observed, then 32 contract cases passed.
- `./gradlew -I .superpowers/sdd/2026-12-17-po-11778-applicant-header-summary/provider-verification.init.gradle test integration --tests '*ApplicantAccountHeader*' --no-daemon`:
  passed with the exact PO-11806 migration on the temporary integration classpath;
  20 HTTP and 9 real repository cases executed, zero failures or skips. This
  ignored init file adds only the original provider resource to the existing
  Gradle suite. The resource was removed from generated output afterwards.
- `./gradlew build --no-daemon`: database task passed both fresh/registered-upgrade
  profiles (`non-live-dev`, 226.327 s; `non-live`, 209.694 s). The overall build
  failed the new Java files' 120-character line checks; those were corrected.
- `./gradlew build -x dbUnitTest --no-daemon`: passed after formatting fixes,
  including generation/compilation, packaging, all style checks, Jira metadata,
  native database framework/selection regressions, 802 unit tests (no skips),
  and 731 integration cases (33 skipped, zero failures/errors). Database results
  were reused only after all 153 input hashes matched both passing profiles.
- The ordinary integration skips were 9 existing At a Glance view cases,
  9 Header view cases, and 15 existing broker-dependent cases. The Header view
  cases were separately executed successfully on the exact provider foundation;
  ordinary baseline skips alone are not verification.
- Packaged/bundled OpenAPI bytes match; generated Header model names and null
  omission annotations were inspected. `git diff --check` passed.
- One fresh independent review found two P2 issues, both fixed: missing creditor
  behind an association must be 404; ambiguous-association fixtures must use
  separate Respondents to respect the existing partial unique index. Regression
  coverage passed. No advisory minors were deferred.

All Gradle commands used
`JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`.
Functional/smoke suites were not run: no compatible running service/provider and
external test-user environment were selected. Their setup and expected outcomes
remain as described above. No external LLD publication, rollout, user assignment,
financial-data completeness, common-contract conformance or logging completion
is claimed.


### PR 442 surname-only regression — 18 December 2026

The review correction makes only Header `forenames` optional, matching
`CommonObjects.IndividualDetails`, `p_insert_parties` and the real PO-11806 view.
`surname` remains mandatory. A contract test accepts the omitted property; the
real repository suite now exercises authenticated HTTP through the service,
mapper and runtime validator with SQL NULL forenames. It asserts 200, ETag,
surname and actual property absence, including rejection of JSON null as an
omission substitute. The fixture change rolls back after each test.

Verification used Java 21, Testcontainers PostgreSQL 17 and PR head `eed975c`.
Commands below used
`JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home` and
`JAVA_TOOL_OPTIONS=`.

- `./gradlew test --tests '*ApplicantAccountHeaderResponseContractTest' --no-daemon`:
  new surname-only contract case failed before the schema fix.
- `./gradlew -I /private/tmp/pr442-provider.init.gradle integration --tests '*ApplicantAccountHeaderRepositoryIntegrationTest.realViewSurnameOnlyApplicantReturns200WithForenamesOmitted' --no-daemon`:
  failed before the schema fix with expected 200, actual 500.
- `./gradlew -I /private/tmp/pr442-provider.init.gradle test integration --tests '*ApplicantAccountHeader*' --tests '*OpenApiSchemaValidatorTest' --tests '*OpenApiRequestBodyAdviceTest' --no-daemon`:
  passed after the fix: 806 unit cases and 30 Header integration cases, no
  failures, errors or skips. The temporary init adds only the unchanged
  PO-11806 V1_81 migration from revision
  `9e8ec06f84398aad606a3a297fb5f2fceb5a2d63` to integration resources through
  the existing Gradle source set. The migration was removed from generated
  output before the ordinary build; no provider SQL is added to this PR.
- `./gradlew build --no-daemon`: both `non-live-dev` and `non-live` database
  profiles passed fresh and registered-upgrade verification. The retained-parent
  framework, database self-tests, 106 contract metadata and 176 selection
  regressions passed. The aggregate integration run exposed an unchanged
  `ApplicantAccountGetIntegrationTest` fixture mismatch: it inserts
  `main_telephone_number`/`other_telephone_number`, while V1_20 supplies
  `telephone_home`/`telephone_business`/`telephone_mobile`. Both conflicting
  definitions are present at PR head `eed975c`; this correction changes neither.
  `./gradlew build --no-daemon` exited 1 at `integration` after 18m 2s;
  735 integration cases, 15 failures in that unchanged fixture setup, 36 skips,
  zero errors. The ordinary Header view cases skip without PO-11806; the
  separate provider run above executed all ten, including this regression.
  Full-build success is therefore not claimed.
- Bundled and packaged OpenAPI bytes match. Generated Header individual details
  marks forenames optional and retains NON_NULL serialization and required
  surname. Independent agent review found no qualifying defects.

This is a response-contract relaxation with synthetic regression data. No
migration, dependency, configuration, authentication or authorisation changes
are needed. Database-object/upgrade testing requirements do not apply to this
correction because no database contract changes. Deployment and rollback need
no additional data work; the existing provider prerequisite still applies.
Functional and smoke checks remain unexecuted because no compatible running
service/provider and test-user environment were selected; use that setup to
verify a surname-only account returns 200 without forenames and health remains
UP. Existing original-ticket logging, conformance, financial evidence and
external LLD publication limitations remain unresolved.

The bounded correction is **Not Agent Complete** under the Common Definition
of Done while the required aggregate build has failing integration cases.
Remediation is to reconcile the existing Applicant Details telephone fixture
with its target schema, then rerun `./gradlew integration` and
`./gradlew build --no-daemon`. The focused Header consumer run above verifies
this review correction independently of that existing setup failure.
