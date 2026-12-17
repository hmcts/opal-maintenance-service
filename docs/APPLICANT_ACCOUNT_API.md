# Applicant account details

`GET /applicant-accounts/{applicantAccountId}` reads the full Applicant details
using the creditor account ID as its only request parameter. The source
contract is `src/main/resources/openapi/ApplicantAccount.yaml`.

## Availability and completion status

The operation is controlled by `release-1c-rm-account-details`. Its default and
unavailable-flag fallback are false. For local LaunchDarkly-disabled runs,
`RELEASE_1C_RM_ACCOUNT_DETAILS_ENABLED` supplies the fallback; its default is
false. Deployed services use their existing LaunchDarkly configuration. This
change does not enable the flag in Helm or local flag files.

This is a partial delivery of PO-11775. Successful-processing PDPO logging is
deferred pending agreement of supported live RM identifiers. This operation
does not yet emit those events. Logging Service and its integration dependency
are unchanged. AC5 and whole-ticket readiness remain unmet; keep the operation
disabled for release until that requirement and the outstanding common-AC
reconciliation have been completed.

This document is local service documentation, not evidence that the external
Maintenance Service LLD has been updated or published. AC8 publication remains
unverified.

## Authorization

- Account viewing requires permission 6 (`SEARCH_AND_VIEW_ACCOUNTS`) in at
  least one Maintenance Business Unit. It does not require that permission in
  the requested account's owning unit.
- Banking temporarily requires permission 11 (`VIEW_CREDITOR_BACS`) in the
  requested creditor account's stored owning Maintenance Business Unit.
  Permission in another unit does not expose banking.
- Without banking permission, the operation still returns applicable account
  details but omits the entire `bank_account_type` object and its nested data.
- Replace the temporary bank permission when the dedicated RM catalogue
  permission is delivered. Actual user/role provisioning remains an external
  dependency; this change creates no permissions or assignments.

## Data and response ownership

The read resolves `respondent_account_parties.associated_account_id` against
the path ID with `association_type = 'Applicant'`. It derives the Respondent
and relationship IDs from that association and the party through
`creditor_accounts.minor_creditor_party_id`. The query returns at most two
association rows so ambiguity is rejected. Alias ordering uses sequence and
alias ID in the same database statement as the account read.

The root `respondent_account_id` is a String. There is exactly one
`applicant_account_party` object, containing distinct creditor, relationship
and party IDs. Party ID also appears inside `party_details`, following the
logical Account object definitions. Internal PostgreSQL BIGINT values are
preserved until conversion to the String response identifiers.

`ETag` is the quoted version of the requested creditor account. A missing or
negative stored version is treated as inconsistent data; no version is
invented. The read never increments a version or mutates account data.

Individual Applicants may have aliases, restrictions and third-party details.
Organisation Applicants have their organisation name and foreign authority
reference; individual-only content is withheld. Bank selection derives from
stored known bank fields: Non-UK details take precedence, then UK details,
then `None or not applicable`. Exactly the applicable details object is
returned. Incomplete entitled representations fail safely rather than
returning a body that violates the response schema.

The current publication schema stores main/other telephone numbers in
`telephone_home`/`telephone_mobile`. The mapper also reads the corresponding
logical `main_telephone_number`/`other_telephone_number` columns when present
in the row projection, allowing the separately owned contact-column change
without a database migration here. It never exposes `telephone_business` as
an invented replacement. Country values are the stored reference identifiers
rendered as Strings; third-party country uses its stored value.

New live response schemas opt into the generator's `x-omit-null-fields`
extension. Existing schemas retain their previous serialization policy.
Response mapping uses an explicit field allowlist and the cached bundled
schema before constructing the generated response. Stored JSON, bank values,
parser diagnostics and raw exception payloads are never returned as errors.

## Error contract

| Condition | HTTP status | Detail |
| --- | --- | --- |
| Missing Applicant association | 404 | `Applicant account not found.` |
| Multiple Applicant associations or invalid stored representation/version | 500 | `An unexpected error occurred while processing your request` |
| Missing account-view permission | 403 | Existing shared permission response |
| False or unavailable release flag | 404 | Existing shared Feature Disabled response; no account read |
| Database resource failure | 503 | Existing shared database-unavailable response |

Errors use the existing Problem JSON and correlation mechanisms. The custom
Applicant 404 does not alter missing-resource behavior for other endpoints.
Exact common-AC alignment remains unverified because the referenced response
ACs and backend unit test guide were inaccessible during this work.

## Verification

Focused coverage includes schema/generated serialization, mapper variants,
owning-unit bank entitlement, any-unit account viewing, PostgreSQL association
resolution, creditor ETag, safe errors, authentication and false flag fallback.
Integration tests use synthetic records and transactional rollback.

Use the repository's Gradle wrapper, test suites and OpenAPI verification
commands in `TESTING.md` and `OPENAPI_GUIDELINES.md`. Execution results and
remaining unmet criteria belong in the delivery evidence; documentation of a
command is not evidence that it passed.
