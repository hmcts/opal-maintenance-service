# Applicant account header summary

PO-11778 defines `GET /applicant-accounts/{applicantAccountId}/header-summary`.
The operation is defined in `src/main/resources/openapi/ApplicantAccount.yaml`
and implemented by `ApplicantAccountApiController`, `ApplicantAccountHeaderService`,
`ApplicantAccountHeaderReader` and `ApplicantAccountHeaderMapper`.
The caller authorised mocking the database integration. HTTP integration tests
supply `ApplicantAccountHeaderDataSource` as a mock; the remaining HTTP,
authorisation, transaction, mapping and schema-validation flow runs normally.
Existing Applicant details and At a Glance operations retain their contracts.

## Admission and processing

The sole required parameter is the positive int64 path `applicantAccountId`,
identifying the Applicant creditor account. There is no request body or
Respondent query parameter. The service evaluates `release-1c-rm-account-details`
with false fallback and requires Search and View Accounts in at least one
Business Unit before entering the account read. The reader uses a read-only
REPEATABLE_READ transaction and rejects missing or ambiguous associations,
mismatched identities and unavailable creditor versions. It validates the
mapped response against the bundled header schema before returning it.

`ApplicantAccountHeaderData` is a narrow persistence projection. Its provider
must look up association_type Applicant by associated_account_id, return the
linked Respondent/relationship and creditor party identities, derive eligibility
from matching Respondent/creditor order terms, and supply the all-date payout
sum. At most two distinct association rows suffice to reject ambiguity. These
database semantics are a documented adapter contract, not query behavior proven
by the mocks.

## Response components

`HeaderSummaryResponse` bundles/generates as
`ApplicantAccountHeaderSummaryResponse`. Its mandatory fields are:

- `applicant_account_id`, `respondent_account_id`,
  `applicant_account_party_id`, `party_id`: positive decimal Strings,
  preserving distinct account, relationship and party identities.
- `account_number`: String; `business_unit_id`: integer 1–32767.
- `version`: non-negative int64; the operation uses the same creditor
  version as existing Applicant reads and returns it as a quoted ETag.
- `party_details`: organisation Boolean and exactly one name branch. Individual
  details contain required surname and optional forenames/title; absent forenames
  are omitted, matching the publication contract. Organisation
  details contain only the required organisation name. Party identifiers remain
  at the root. Full details, addresses, contact, restrictions and banking are
  not permitted in this projection.
- `account_status_reference`: matching `account_status_code` and
  `account_status_display_name` pairs L/Live or C/Completed, from the linked
  Respondent.
- `is_creditor`: Boolean; `has_outstanding_case_hearing`: FALSE-only Boolean.

For creditors, `awaiting_payout` and `payment_hold` are mandatory. Awaiting
payout is a non-negative number in multiples of 0.01, representing the sum of
all creditor transactions with `payment_processed IS FALSE`, without a date
window, or zero when none qualify. Payment hold reflects stored
`creditor_accounts.hold_payout`. Both properties must be absent for non-creditors,
including when their proposed value is null. The caller confirmed the all-date
interpretation; the DB-owned view ticket specifies the same rule.

All five header objects reject additional properties and generate NON_NULL
serialization without changing existing DTO serialization. The existing
full-party schemas are not reused or broadened.

## Verification and remaining delivery

`ApplicantAccountHeaderSchemaTest` exercises the bundled schema and generated
model serialization, including required identity/status fields, paired status
labels, name branches, excluded personal fields, creditor omission rules,
decimal constraints, stored hold values and version/Business Unit boundaries.
`ApplicantAccountHeaderServiceTest` exercises the real reader and mapper with a
mocked database projection. `ApplicantAccountHeaderConfigurationTest` proves
default adapter failure and replacement by a supplied adapter.
`ApplicantAccountHeaderIntegrationTest` exercises the actual HTTP/security and
read-only transaction flow, exact error responses, response schema/ETag and
omission behavior, with only the database projection and external dependencies
mocked. It verifies zero Logging Service calls for every scenario.

| Condition | Response |
| --- | --- |
| Nonnumeric, overflowing or nonpositive path ID | Shared 400 Problem Details. |
| Unauthenticated / missing Search and View Accounts | Shared 401 / 403; no account read. |
| Release flag false or unavailable | Shared 404 Feature Disabled; no account transaction/read. |
| Missing Applicant association/account | Shared 404 Entity Not Found, safe reason Applicant account not found. |
| Conflicting associations, mismatched identity, invalid status/name/payout | Safe shared 500 without stored data or raw diagnostics. |
| Null/negative governing creditor version | 409 applicant-version-unavailable; no invented ETag. |
| Database/transaction acquisition failure or missing production adapter | Shared 503 database-unavailable. |

Errors use application/problem+json and shared correlation metadata; successful
ETag and account data are omitted on failure. The caller explicitly removed
Logging Service/Consultation integration. No header processing event or audit
adapter is introduced; ordinary safe diagnostics and correlation are retained.

The separately owned `public.v_applicant_accounts_header` and its transaction
source schema are absent from the inspected implementation baseline. Their
concrete delivered columns and real query evidence are required before replacing
the mocked persistence boundary. `ApplicantAccountHeaderConfiguration` supplies
a conditional default that throws a database-unavailable exception, producing
503 for an otherwise admitted request when no production adapter is configured.
It never returns fabricated account data or treats a missing adapter as an
empty database result. Register a real `ApplicantAccountHeaderDataSource` bean
to replace it. DB-owned migration delivery remains outside this BE change.

External Common ACs, test guidance and technical-decision verification remain
outstanding; local checks do not replace them. Full ticket/Common
and Backend Definition of Done completion, external LLD publication, deployed
data completeness and rollout verification are not claimed.
