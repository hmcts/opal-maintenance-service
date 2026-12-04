# Applicant account header summary contract

PO-11778 defines `GET /applicant-accounts/{applicantAccountId}/header-summary`.
This change supplies its resource-owned response components in
`src/main/resources/openapi/ApplicantAccount.yaml`. **The HTTP operation,
controller/service and production view adapter are not delivered.** The path
is intentionally absent from OpenAPI until the real consumer can be delivered;
existing Applicant details and At a Glance operations retain their contracts.

## Response components

`HeaderSummaryResponse` bundles/generates as
`ApplicantAccountHeaderSummaryResponse`. Its mandatory fields are:

- `applicant_account_id`, `respondent_account_id`,
  `applicant_account_party_id`, `party_id`: positive decimal Strings,
  preserving distinct account, relationship and party identities.
- `account_number`: String; `business_unit_id`: integer 1–32767.
- `version`: non-negative int64; the future operation uses the same creditor
  version as existing Applicant reads and returns it as a quoted ETag.
- `party_details`: organisation Boolean and exactly one name branch. Individual
  details contain required forenames/surname and optional title; organisation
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
These are contract tests; they do not prove the future query or HTTP behavior.

The separately owned `public.v_applicant_accounts_header` and its transaction
source schema are absent from the inspected implementation baseline. Their
concrete delivered columns and real PostgreSQL consumer evidence are required
before completing persistence and HTTP integration. No mock or empty fallback
is supplied. DB-owned migration delivery remains outside this BE change.

External Common ACs, test guidance and technical-decision verification remain
outstanding; local checks do not replace them. The caller explicitly removed
Logging Service/Consultation integration for this endpoint; ordinary safe
application diagnostics and correlation remain required. Full ticket/Common
and Backend Definition of Done completion, external LLD publication, deployed
data completeness and rollout verification are not claimed.
