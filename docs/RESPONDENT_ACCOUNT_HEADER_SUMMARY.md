# Respondent Account Header Summary

Local Maintenance Service LLD supplement for PO-11780. This endpoint currently
uses a provisional consumer fixture. Production DB compatibility and external
LLD publication/readback remain unverified.

## References and scope

The implementation baseline is Maintenance
`de9c749c78547299d4b9c34809735a696b903f57` on `PO-11780`. Context evidence was
inspected in the dirty working tree at
`99e19810645213305457ac405e2209cd3f2930a2` of `opal-rm-agent-context`:

- `rm/account-details/tickets/v2/be/be-get-respondent-account-header-summary-v2.md`.
- Promoted `rm/account-details/TDIA- RM - Account Details (ACD).md` and the
  user-referenced `rm/account-details/output/tech-design-ia-v5.md`, Header sections.
- `rm/account-details/tickets/v2/db/db-v-respondent-accounts-header-v2.md`.
- `rm/account-details/tickets/v2/fe/fe-story-respondent-summary-v2.md`.
- `rm/common/design-collateral/api-specification/account-details/get-respondent-header.md`.
- Account Common Object Definitions and `rm/common/data-model/rm_target_data_model.xlsx`.

The 2 December 2026 alignment starts from rebased Maintenance `e060e04`, with
current Header evidence checked at context revision `5140a9f`. It removes the
intermediate Header DTO and shares Consultation publication with At-a-Glance;
the agreed Header wire contract and conditional-response behaviour are retained.

The user approved one database query, temporary SQL support and the written
consumer contract, including a body version plus ETag, on 25 November 2026.
The endpoint supplies the persistent Respondent Header across Account Details
tabs. DB-owned migrations/production view joins and FE behavior are separate work.

## HTTP contract

`GET /respondent-accounts/{respondentAccountId}/header-summary` accepts a positive
int64 account ID and no request body. The resource-owned source contract is
`src/main/resources/openapi/RespondentAccount.yaml`; generated models/bundles
are build output. The Header uses its own projection schemas because the
At-a-Glance individual and full-detail models have different fields/requiredness.

| Response property | Behavior |
| --- | --- |
| `respondent_account_id` | Requested account identity, decimal string |
| `respondent_account_party_id` | Respondent association's own primary key, decimal string |
| `party_id` | That association's `associated_account_id`, decimal string |
| `account_number`, `account_type` | Stored account number; fixed `Respondent` type |
| `business_unit` | Owning BU ID/code/name; SMALLINT ID remains a JSON integer |
| `case_type` | Existing REMO case-type value or explicit null; FE displays null as Unknown |
| `account_status_reference` | `account_status_code`/`account_status_display_name`: L/Live or C/Completed |
| `individual_details` | Required forenames/surname and optional title only |
| `payment_state_summary` | Stored `balance`, `arrears`, and date-only `date_arrears_last_updated` |
| `version_number` | Governing account version as an opaque decimal string |
| `enforcement_status_summary` | Entire value explicitly null |
| `has_outstanding_case_hearing` | Always false |

ETag contains the same governing version, quoted. BIGINT IDs/versions remain
`Long` internally and become decimal strings at the response boundary to avoid
browser numeric rounding. BU remains `Short`; amounts remain `BigDecimal` and
are returned without a new calculation, rounding rule or sign restriction.
The arrears timestamp's `LocalDateTime.toLocalDate()` preserves its stored
calendar date; it is not recalculated from the server clock.

Title is omitted when absent. Case type and enforcement remain explicit nulls.
No DOB, age, address, contact, restriction, Applicant, banking or hearing/
enforcement lookup is included. The fixed null/false validation is expressed
through Header `if`/`then` constraints: the installed generator otherwise emits
invalid inline null/Boolean enum code. The packaged runtime schema retains those
constraints and the generated Java properties retain their correct types.

Successful Header responses negotiate `application/json` only; an authenticated
problem-only Accept receives 406 before account access. Error responses retain
Problem Details. The concrete Header mapping narrows the generated interface's
combined success/error media-type list without changing At-a-Glance negotiation.

The Header GET/HEAD route is registered in the inherited
`RespondentAccountReadExceptionHandler`, preserving its documented 406 response.
Negotiation can fail before controller selection, so the single advice matches
the parsed request path and method explicitly. It retains the At-a-Glance
correction from the parent story, shared Problem Details and fixed safe messages.
Unlisted paths and methods delegate to the existing shared handler.

## Read, access and failure boundaries

The existing controller delegates to `RespondentAccountService.getHeaderSummary`
within one read-only transaction. `RespondentAccountHeaderRepository` exposes
only a bound native JPA query anchored on the existing immutable account entity.
It reads `public.v_respondent_accounts_header`, LEFT JOINs
`public.respondent_account_parties` on account ID and
`association_type = 'Respondent'`, and caps results at two.

The join supplies the relationship and Party IDs without modifying the fixed
view or making another database/HTTP call. The view itself is not a managed
entity with assumed unique-account identity. Explicit aliases feed the typed
Header projection. `RespondentAccountHeaderMapper.toResponse` maps that projection
directly to the generated response, without an intermediate DTO. Native amounts,
timestamp, BIGINT and SMALLINT widths are preserved; case/status inputs are cast to text.

The HTTP feature gate evaluates `release-1c-rm-account-details` with the existing
false fallback. Disabled/unavailable means 404 Feature Disabled before account
queries. Authentication remains required. Default/global flag configuration is
unchanged; a new Header view is required before enabling this endpoint in a target.

Service order is: no Header row -> 404; require Search and View Accounts (6) in
the stored owning BU -> 403 if denied; then reject ambiguous rows or a missing
governing version -> safe 500. Permission only in another BU does not authorize
the read. Missing Respondent association retains the Header via LEFT JOIN but
fails mandatory-ID response validation with 500. It is not an absent account.
Duplicate associations/projections are integrity/result-shape failures rather
than a reason to choose an arbitrary row.

Response schema validation precedes the event. Missing mandatory names, BU
details, financial/date data or identities fail safely with no ETag or successful
Consultation. Unknown stored status/case codes also fail without raw-value
diagnostics. Header HTTP handling retains 400/401/403/404/406/408/500/503 outcomes.

## Consultation mapping and trigger

The Header uses the Header-response overload of `ConsultationLogger.logConsultation`,
which selects returned Respondent personal data and obtains its Party ID from
the validated response. No separate projection or Party ID argument is passed.
Header and At-a-Glance share internal event creation and actor/IP/time/correlation
metadata handling, with response-specific participant selection. The redundant
Header DTO and participant resolver are removed.

`RespondentAccountPersonalDataEvent` and the existing after-commit listener are
unchanged. No additional category, logging service, queue or business retry is introduced.

| Logging field | Source |
| --- | --- |
| `businessIdentifier` | `View Account Details - Respondent` |
| `category` | `CONSULTATION` |
| `createdBy.identifier` / type | Authenticated Maintenance user ID, decimal string / `OPAL_USER_ID` |
| `individuals` | Validated Header response `party_id`, mapped from Respondent association `associated_account_id`, decimal string / `RM_PARTY_ID` |
| `createdAt` | One server Clock instant, transferred in UTC |
| `ipAddress` | Existing authenticated request-IP resolution; actual remote address fallback |
| Failure correlation | Operation ID captured before transaction completion |

A valid Header returning Respondent name produces exactly one call to
`personalDataAccessLogAsync`, with one Respondent Party identifier. Linked
Applicant/Authority associations alone add no identifiers or calls. A logger
input with no returned personal data produces none; mandatory missing HTTP name
data instead fails response preparation. A returned name without its Party ID
cannot silently suppress required logging. The logger converts the Header's
decimal-string Party ID to the existing event's `Long` identifier; distinct
account and relationship IDs are not substituted.

HEAD and matching conditional GET responses return no personal-data body and
produce zero Consultation calls. Before queuing the event, the service uses a
request-only Spring `ServletWebRequest` to evaluate the same governing ETag
condition as MVC, without changing the HTTP response. MVC later supplies the
304/HEAD response behavior. A nonmatching conditional version returns the normal
body and records one Consultation. Authorization and required-data validation
still precede this decision; after-commit publication remains unchanged.

Disabled, denied, invalid, missing, failed or unsuccessful response preparation
produces zero calls. The internal event is raised only after response validation
and participant selection. External publication runs after successful commit
using the existing `AFTER_COMMIT` listener with `fallbackExecution=false`.
A real read followed by rollback produces no publication; outside-transaction
events are ignored.

Publisher false/throw preserves the successful body and ETag, logs only the
fixed operation/correlation diagnostic and does not repeat the account read.
The GET does not wait for downstream consumption/storage. Counts describe this
endpoint's integration invocations, excluding infrastructure retry/redelivery.
Names, addresses, DOB/NINO, contact/bank values, notes/comments, bodies and raw
exception text are excluded from event diagnostics and application failure logs.

## Temporary support and provider cutover

The two Header SQL fixtures under `src/integrationTest/resources/db/account-details`
remain versioned for CI. Personal non-Flyway preparation commands are kept outside
version control. The separate PG17 Compose database on port 55432 is reused for
local verification. These fixtures add a test-owned flat projection and
synthetic real base/reference/Respondent association records, with distinct IDs.
They never replace an existing real view and do not run at application startup.
Integration tests use their own PostgreSQL Testcontainer and atomic owned-data
reset, not that manually started database. Invalid-result backing values can
be null without relaxing production constraints.

The nominal Header view catalogue is `respondent_account_id`/`version_number`
(BIGINT), `business_unit_id` (SMALLINT), BU code/name, account number, nullable
casefile type, status, Respondent title/forenames/surname, `account_balance`/
`total_arrears` (NUMERIC), and `date_arrears_last_updated` (TIMESTAMP). All are
required for a valid response except title/case type. Association/Party IDs come
from the real joined table. Exact aliases/shape are provisional consumer choices.

Provider package: the Header DB ticket above, owned by the DB team. A named
assignment and reviewed delivered revision are not supplied. It must deliver
the real view/migration, exact alias/type/nullability/cardinality contract,
provider pgTAP/fresh/upgrade evidence and required DB LLD coverage. Its descriptive
field list currently omits the required arrears timestamp; the API/object model
and existing real base table require that input, and this fixture includes it.

Before final integration acceptance, inspect that delivery, reconcile the
repository/mapping, replace only the relevant provisional setup, recreate the
disposable target with real Flyway delivery, seed real synthetic account graphs
and rerun the Header endpoint scenarios and At-a-Glance regressions. Keep any
independent Summary-view dependency explicit. No production schema delivery,
production joins or migration acceptance is proved by these flat fixtures.

The older indicative logical API omits required Header fields, says permission
in any BU and gives `-` for missing case type. The selected ticket/TDIA/FE support
the implemented fields, owning-BU access and FE Unknown display. The exact JSON
names and body version were user-approved consumer choices; they do not imply
that the local logical API export or live Confluence page has been updated.

## Acceptance criteria and verification

| AC | Implementation and verification surface |
| --- | --- |
| AC1 | Header contract/mapper and complete HTTP response, native widths, stored amounts/date, labels, null case and version/ETag tests |
| AC2 | Native query and PostgreSQL projection/role-decoy/missing/duplicate/large-ID integration cases |
| AC3 | Packaged schema and HTTP assertions for null enforcement/false hearing |
| AC4 | Owning-BU allowed/denied/wrong-BU cases and zero logging on denial |
| AC5 | Disabled/unavailable flag cases with zero account-repository/logging interactions |
| AC6 | Captured DTO mapping/count/privacy tests, preparation failures, real commit/rollback and publisher false/throw cases |
| AC7 | Invalid IDs, authentication, not-found, unacceptable media, timeout, unavailable DB and safe server-error scenarios |
| AC8 | Existing JPA/MapStruct/label/date/flag/after-commit patterns, generated/packaged contract and repository checks |
| AC9 | This local supplement; external Maintenance LLD publication/readback is unverified |
| AC10 | Header mapper/contract/participant unit tests and combined Respondent PostgreSQL/HTTP integration class |

Exact final commands/results, review findings, applicable Definition of Done
assessment and operational/manual checks are recorded in the execution handoff.
Final production-DB verification and required external evidence remain pending;
provisional backend test success does not complete those acceptance steps.

## Executed verification — 25 November 2026

`./gradlew build jacocoTestReport --no-daemon` passed in 17m 9s against the final
executable change. It ran 789 unit cases with zero failures, and 731 integration
cases with zero failures: 716 passed and 15 existing real-broker opt-in cases
were skipped. All 95 combined Respondent Header/At-a-Glance integration cases
passed. Both fixed database profiles, registered upgrades, native framework
checks, static analysis, Jira metadata and packaging checks passed.

The skipped cases belong to the existing Draft Casefile queue, queue consumer
and publication-broker QA classes, gated by `RUN_SERVICE_BUS_TESTS=true`. They
require a dedicated test queue and explicit delivery settings; no live-broker
acceptance is claimed. Header producer DTO/count/rollback/failure behavior uses
the existing mocked integration boundary and was executed separately.

Combined unit/integration coverage reports 100% line coverage for the Header
service method, Header HTTP method, handwritten Header mapper, Header participant
overload and response validator. The Header service method has 87.5% branch
coverage; generated mapper code is reported separately. The compiled application
class target is Java 21 (major version 65).

A fresh independent review found two P2 HTTP issues. Matching quoted/weak
conditional GET and HEAD audit assertions failed before the eligibility fix,
and problem-only Accept failed with 200 before the negotiation fix. All five
focused regression invocations, including a nonmatching-version positive
control, then passed; the final full suite above also passed. Existing equivalent
At-a-Glance edge behavior is unchanged and remains separate follow-up work.

The two manual Header SQL files were applied successfully to the verified
isolated PG17.12 target on `127.0.0.1:55432`; the exact association, version and
stored-amount lookup passed. Its 44-entry Flyway history fingerprint was unchanged.
This verifies local preparation only. Authenticated standalone HTTP/smoke and
external LLD publication/readback were not run because the required access/setup
remains unavailable. Real DB-view consuming verification remains dependent on
the DB team's delivery. Delivery status is **Not Agent Complete** for those
outstanding acceptance steps.
