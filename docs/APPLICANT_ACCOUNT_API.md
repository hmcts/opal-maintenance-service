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

This is a partial delivery of PO-11775. Applicant PDPO submission now gates
successful completion, following Maintenance PR #423 / PO-11857. Logging Service
PR #393 supplies the required RM identifier enum values; it must be merged and
its migration applied to the target Logging Service database before enabling
this endpoint. Queue acceptance alone cannot establish downstream identifier
support or eventual persistence. Logging Service and the integration dependency
are unchanged here. Keep the operation disabled until provider support and the
outstanding shared-guidance/LLD requirements have been verified.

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

Individual Applicants require a surname; forenames are optional and omitted
from the response when stored as NULL. They may have aliases, restrictions
and third-party details.
Organisation Applicants have their organisation name and foreign authority
reference; individual-only content is withheld. Bank selection derives from
stored known bank fields: Non-UK details take precedence, then UK details,
then `None or not applicable`. Exactly the applicable details object is
returned. Incomplete entitled representations fail safely rather than
returning a body that violates the response schema.

The current checked-in schema stores telephone numbers in `telephone_home` and
`telephone_mobile`; PATCH maps the main/other API fields to those columns. The
GET mapper also supports renamed main/other columns when present in a supplied
projection. It never exposes `telephone_business` as an invented replacement.
Country values are the stored reference identifiers
rendered as Strings; third-party country uses its stored value.

New live response schemas opt into the generator's `x-omit-null-fields`
extension. Existing schemas retain their previous serialization policy.
Response mapping uses an explicit field allowlist and the cached bundled
schema before constructing the generated response. Stored JSON, bank values,
parser diagnostics and raw exception payloads are never returned as errors.

## Personal-data logging

After authorisation, lookup and response validation, Maintenance publishes an
identifier-only event. A synchronous `BEFORE_COMMIT` listener calls the existing
asynchronous logging transport. A false return or runtime exception aborts the
read transaction and produces a sanitized HTTP 503 without Applicant details
or ETag. This approved PO-11857 behaviour replaces the older ticket wording
that called for after-commit logging and preserved HTTP 200 on transport failure.
No successful-access submission occurs for denied, invalid, missing, ambiguous,
invalid-representation or rolled-back reads. An event outside a transaction is
not dispatched. A later commit failure can still occur after queue acceptance;
there is no distributed atomicity between PostgreSQL and the logging queue.

The operation submits one `CONSULTATION` payload, named `View Account Details`,
containing the subjects actually represented in the response:

| Returned subject | Identifier type | Stored identifier |
| --- | --- | --- |
| Individual Applicant | `RM_PARTY` | `parties.party_id` |
| Returned third-party contact | `RM_THIRD_PARTY_CONTACT` | `third_party_contact.third_party_contact_id` |

The duplicate Party ID locations and aliases identify the same Applicant, so
there is one party entry. Respondent account, creditor account, relationship and
alias IDs are not substituted for people. This GET returns no debtor details
and does not use `RM_DEBTOR_DETAIL`. Organisation-only responses omit the
individual/contact projection and cause zero logging calls, even if unused
contact data exists in storage. Contact rows have no person/organisation flag;
a returned named contact is treated as potentially identifiable and audited.

Actor metadata uses the authenticated `OPAL_USER_ID`, server time in UTC and
normalized request IP. Names, addresses, banking values and exception payloads
are excluded. Diagnostic failures use a fixed operation message and existing
request correlation, without raw downstream exceptions.

## Error contract

| Condition | HTTP status | Detail |
| --- | --- | --- |
| Missing Applicant association | 404 | `Applicant account not found.` |
| Multiple Applicant associations or invalid stored representation/version | 500 | `An unexpected error occurred while processing your request` |
| Missing account-view permission | 403 | Existing shared permission response |
| False or unavailable release flag | 404 | Existing shared Feature Disabled response; no account read |
| Database resource failure | 503 | Existing shared database-unavailable response |
| Logging submission rejected or throws | 503 | `The personal data logging queue is currently unavailable` |

Errors use the existing Problem JSON and correlation mechanisms. The custom
Applicant 404 does not alter missing-resource behavior for other endpoints.
Exact common-AC alignment remains unverified because the referenced response
ACs and backend unit test guide were inaccessible during this work.

## Verification

Focused coverage includes schema/generated serialization, mapper variants,
owning-unit bank entitlement, any-unit account viewing, PostgreSQL association
resolution, creditor ETag, safe errors, authentication and false flag fallback.
Database integration tests use synthetic records and transactional rollback.
Logging tests also exercise actual service transaction completion and HTTP
responses with mocked persistence and transport, plus commit/rollback dispatch.

Use the repository's Gradle wrapper, test suites and OpenAPI verification
commands in `TESTING.md` and `OPENAPI_GUIDELINES.md`. Execution results and
remaining unmet criteria belong in the delivery evidence; documentation of a
command is not evidence that it passed.

## Applicant At a Glance

The separate PO-11777 summary operation and its after-commit logging lifecycle
are documented in [Applicant Account At a Glance](APPLICANT_ACCOUNT_AT_A_GLANCE_API.md).
The full GET behavior described above remains unchanged.

## Applicant amendment logging component

PO-11779 adds `ApplicantAccountAlterationPersonalDataLogging` as a separate
component for the Applicant PATCH save. Its caller supplies only identifiers of individuals whose personal
data actually changed, retaining removed contact IDs before deletion and using
persisted IDs for new contacts. It calls `publish` once inside the save
transaction after mutation, flush, audit finalisation and version update.

The component submits one `ALTERATION` payload named `Amend Applicant Details`
after commit, grouping distinct `RM_PARTY` and `RM_THIRD_PARTY_CONTACT` identifiers.
It captures authenticated actor ID, request IP, server UTC time and correlation
metadata before transaction completion. Empty subject sets, rollback and
publication outside a transaction produce no submission. Transport rejection or
exception produces a non-sensitive operation/correlation diagnostic and does not
throw or replay the business write. This callback does not guarantee delivery
across a process crash or verify downstream persistence.

Existing GET Consultation logging keeps its lifecycle described above. The new
component does not determine bank-amendment entitlement or grant permissions;
the PATCH service below detects changed subjects. Incoming Logging Service
identifier support is user-confirmed; deployment verification and external LLD
publication remain outstanding.


## Applicant PATCH

`PATCH /applicant-accounts/{applicantAccountId}` accepts a String creditor account
ID, a required quoted non-negative String `If-Match` version, and exactly one
complete `applicantDetails` object. Nested field names follow the GET projection.
The generated request envelope holds a schema-validated JsonNode form, allowing
explicit null removal without binding optional fields to JsonNullable wrappers.
Unknown and response-only properties are rejected from the original request.

The controller uses the existing release flag and false fallback. The service
locks the creditor account, checks `ACCOUNT_MAINTENANCE` (permission 7) in its
stored owning Maintenance Business Unit, checks the governing version, then locks
and resolves the Applicant association, party, aliases and contact. It preserves
account/relationship/party identities and individual/organisation type.
Edits to a Party or its aliases fail with HTTP 409 if another creditor account or
Respondent association uses that Party. In-place contact edits similarly reject
shared creditor/Respondent contacts. Removing this account's contact association
is allowed and retains any contact still referenced elsewhere. The account's
permission and version do not authorise changes to another account's shared rows.

One Java transaction and JPA EntityManager connection perform audit initialisation,
parameterised mutations, flush, audit finalisation with `ACCOUNT_DETAILS`, and
governing-version increment. Party field changes update only the Party timestamp;
alias/contact-only edits preserve both entity timestamps. Retained aliases keep
ID/sequence, new aliases receive generated IDs, and absent aliases are removed.
Omitted/null optional values clear; required values and supplied optional objects
must validate. Individual Applicants require a surname; forenames may be omitted
or null, allowing unrelated edits to preserve surname-only Applicants.
Telephone amendments write the current Party `main_telephone_number` and
`other_telephone_number` columns introduced by V1_79; omitted or null numbers clear
the stored values. Countries are checked against stored reference data. Date of birth
accepts today/past under the live Account object definition and rejects future dates.

The saved GET representation is returned with the new ETag. No-change saves still
advance the governing save token but generate no amendments or processing event.
The service uses the separate after-commit Alteration component above and never
invokes the GET Consultation logger for an amendment.

### Explicit delivery limits

Bank-amendment entitlement (GAP-002) remains unresolved by user instruction.
Permission 11 is used only for response visibility. Submitted banking must match
the saved banking; any attempted banking change is rejected with HTTP 403 before
mutation or audit. Omitted withheld banking and pay_by_bacs are preserved.
A reader entitled to banking must supply the current bank selection in the complete
form. This fail-closed boundary does not implement authorised banking changes,
bank clearing or BACS recalculation, and must not be described as full AC5 completion.

The production audit gateway calls the separately owned `p_audit_initialise` and
`p_audit_finalise` creditor-account signatures. Those routines and the creditor
audit view are absent from the current migrations. Enablement requires their
provider delivery and real audit verification; missing routines fail and roll back
the save, never bypass audit. PATCH integration tests substitute the audit gateway
while exercising real HTTP, JPA/database changes, transaction rollback and logging.
They do not establish real audit-view field coverage or amendment records.

Permission assignments, provider rollout, full audit integration and external LLD
publication remain unverified. Existing common-guidance evidence limitations still
apply. Keep the operation disabled until these prerequisites and the banking
policy are resolved. No migration or permission provisioning is introduced here.
