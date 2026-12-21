# Respondent Account Party

Local Maintenance Service LLD supplement for PO-11784. The backend is implemented
against the real base-table graph with a temporary two-column telephone overlay.
Production provider compatibility and required external acceptance remain
unverified: **Not Agent Complete** until the dependencies below are satisfied.
This supplement prepares the canonical service LLD update; it does not establish
that a live page has been published or read back.

## Scope and references

The current alignment starts from Maintenance `462800c` on `PO-11784`, rebased
onto Header `be027d8` and At-a-Glance `b2a62e4`. Current context evidence was
inspected in the working tree at `5140a9fb28c83e6ea147ae9aeb1132fb86b401cb` of
`opal-rm-agent-context` (untracked local material present):

- `rm/account-details/tickets/v2/be/be-get-respondent-account-party-v2.md`.
- Captured approved ticket `rm/account-details/tickets/approved/be/PO-11784.md`.
- Promoted `rm/account-details/TDIA- RM - Account Details (ACD).md`.
- `rm/common/design-collateral/RM Account Common Object Definitions.md`.
- `rm/common/design-collateral/api-specification/account-details/get-respondent-details.md`.
- Get Respondent Account Party block in `rm/account-details/tickets/v2/be/be-api-spec-tickets-v2.md`.
- `rm/account-details/tickets/v2/fe/fe-story-respondent-tab-v2.md`.
- `rm/account-details/tickets/v2/db/db-parties-v2.md` (PO-11803).

The current BE ticket, approved export, TDIA, logical API and API specification
ticket agree on the account-only singular route. The FE ticket still describes
the previous two-ID route and needs consumer/documentation alignment; no legacy
route alias is exposed. Owning-BU permission is retained despite the logical
page's broader any-BU wording. The linked shared Logging Service LLD is currently
unavailable through the context resolver; the producer mapping below remains
explicit and tested, without claiming fresh shared-document verification.

The user approved one query, complete response/Consultation mapping, strict
Account data-shape requirements, and retaining the governing DB-version ETag.
PUT, FE, production migrations, publication changes, audit routines and other
account endpoints are separate work.

## HTTP and response mapping

`GET /respondent-accounts/{respondentAccountId}/respondent-account-party`
accepts one positive int64 account ID and resolves its Respondent association. Source schemas belong to
`src/main/resources/openapi/RespondentAccount.yaml`. The eight new generated
`RespondentAccountParty…` models and packaged bundle are build output, not
separately maintained exports. Cached packaged-schema validation runs before
successful-processing events are queued.

The response root contains `respondent_account_id`, `version_number` and
`respondent_account_party`. That nested resource contains its own
`respondent_account_party_id`, distinct `party_id`, required `individual_details`
and `address_details`, and optional `contact_details`, `employment_details` and
`third_party_details`.

| Response field/group | Persisted source and behavior |
| --- | --- |
| Root account ID/version | `respondent_accounts.respondent_account_id/version_number`; non-null, nonnegative governing version |
| Relationship ID | Matching `respondent_account_parties.respondent_account_party_id`, not the Party PK |
| Party ID | Joined `parties.party_id`, checked against relationship `associated_account_id` |
| Individual title/names | Party `title/forenames/surname`; names required nonblank |
| DOB/Age | Party `birth_date` as date-only LocalDate; completed-year Age string derived on read |
| NINO | Party `national_insurance_number` |
| Other Personal Information | `debtor_detail.other_personal_information`, independently of employment |
| Restriction | Stored flag; nonblank reason required/returned when true and omitted when false |
| Aliases | Saved alias ID, integer sequence 1–5, forenames/surname; sorted sequence then ID; [] when absent, maximum 5 |
| Respondent address | Party address lines 1–5, postcode, saved Country ID and joined Country name |
| Contact | Party `email_1/email_2/main_telephone_number/other_telephone_number` |
| Employment | Debtor employer name, employee reference, employer address/Country, `employer_email/employer_telephone` |
| Third party | Referenced contact `name_organisation/relationship/reference` and address/`country` plus joined Country name |

BIGINT IDs and version remain Long internally and become exact decimal strings
at the API boundary, including values above 2^53. BU remains Short internally;
alias sequence remains Integer. The quoted ETag contains the same DB version as
the root body property. No fingerprint or other version source is introduced.

Absent optional objects/scalars are omitted, not null or empty objects. Contact
is absent only when all four source values are null. Employment exists if any
employer-specific stored value exists; it requires name, address line 1 and resolved
Country. Other Personal Information alone does not create employment. Third-party
presence follows the saved account reference; a missing referenced contact is a
server data error. Each address requires nonblank line 1/Country name and a saved,
resolved Country ID. Inactive historical Countries remain readable.

No telephone fallback, truncation, normalization, alias renumbering or merging
is performed. Duplicate alias sequences on distinct IDs are retained. Six aliases,
invalid alias sequences, organisation aliases, missing required names/restriction
reason, partial employment and corrupt referenced data fail safely with 500.

Age uses one injected Clock instant and its UTC date, then
`Period.between(dob, today).getYears()`, consistently with the existing Account
mapper. Birthday/leap boundaries are covered; no DOB omits DOB/Age and a future
DOB fails safely. Stored dates retain their calendar date.

## Persistence, access and failure boundaries

The existing controller delegates to `RespondentAccountService.getParty` in one
read-only transaction. `RespondentAccountPartyRepository` is a read-only Spring
Data repository anchored on the existing immutable account entity. One bound
native SELECT reads account, relationship, Party, aliases, debtor/contact and
Country rows. It creates no view or managed writable entity graph.

The relationship LEFT JOIN uses the account PK and
`association_type = 'Respondent'`; callers do not select a relationship. The Party join
uses `associated_account_id = parties.party_id`. Expected and joined identities
are selected separately, including debtor/contact/Country references. The Party
must have `account_type = 'Respondent'` and cannot be an organisation. Country
joins have no active filter. Rows are ordered by relationship ID, then alias sequence/ID, with LIMIT 6.
A valid relationship has at most five alias rows, so the sixth row exposes
excess aliases or a second Respondent association. Multiple Respondent
relationships fail with 500, including two relationships to the same Party;
multiple aliases on a single relationship are assembled into one resource.

The service explicitly calls `RespondentPartyValidator.validate(rows, today)`
and then `RespondentAccountPartyMapper.toResponse(rows, today)`. No separate assembler
or copied internal Party/Alias DTO remains. The read query already provides alias
sequence/ID ordering, so mapping only converts that ordered database representation
into the JSON response and nested alias objects. A missing LEFT JOIN alias becomes
an empty response array; saved alias IDs and order are preserved.

The mapper's single public method returns the complete response DTO. Simple
intermediate conversions stay private, with protected MapStruct generation hooks
for nested response fields. The mapper does not call validation or persistence.
`RespondentAccountResponseValidator` separately checks the completed API schema.
These boundaries follow the repository's public-mapper convention.

`RespondentPartyValidator` now guards only rules that are not established by
storage constraints or the serialized representation: a single Respondent
relationship, the expected individual Respondent target/type, no organisation
aliases, and a DOB no later than the request's UTC date. The same date is supplied
to age mapping. The service separately handles account/association existence and
authorization.

The read does not repeat required-field, nonblank-text, ID/version-bound or
alias-count/sequence checks already present in the response schema. Database
primary/foreign keys and NOT NULL constraints retain their own integrity role.
Nullable fields and conditional requirements are not assumed valid merely because
they were saved: missing/invalid mapped data still fails response-schema validation
with a safe 500 and no personal-data response, ETag or Consultation.

Employment is mapped whenever any stored employment field is present, rather than
only when employer name exists. This lets schema validation reject an incomplete
employment group instead of silently omitting it. Other Personal Information alone
still does not create employment. Optional groups remain absent when their source
data is absent. No input/publication validation or production DB changes are made.

Processing order:

1. No account row: safe 404.
2. Require Search and View Accounts (permission 6) in stored owning BU:403 if denied.
3. No Respondent association for this account: safe 404.
4. Ambiguous relationships, invalid Party target/type, organisation aliases or future DOB: safe 500.
5. Map the database rows into the response/Age and validate the packaged schema; invalid required fields or values fail safely with 500.
6. Shared `ConsultationLogger` selects returned participants and queues an immutable internal event.
7. Return the body and governing version. After successful transaction commit, the logging listener
   waits for MVC to finish and publishes only for a 200 response with a body; HEAD and 304 produce no Consultation.

The existing `release-1c-rm-account-details` gate requires explicit true. False
and unavailable evaluation return 404 Feature Disabled before account access.
Authentication remains required. Success negotiates application/json only;
problem-only Accept and an effective JSON quality of zero are rejected before
account access. A specific JSON exclusion takes precedence over a broader
wildcard; a specific JSON allowance takes precedence over a wildcard exclusion.
Common safe Problem JSON
covers 400/401/403/404/406/408/500/503 without ETag or personal data.

The account-only Party GET/HEAD route is registered in the inherited
`RespondentAccountReadExceptionHandler`, alongside At-a-Glance and Header.
Negotiation can fail before controller selection, so this single advice matches
the parsed path and method explicitly to preserve the documented 406 response.
It uses shared safe Problem Details and delegates unlisted requests to the
existing shared handler, retaining other APIs' current behaviour.

Matching quoted/weak version validators retain Spring's 304/no-body/no-Consultation
behavior. Ordinary and nonmatching reads return/log the prepared resource.
Installed Spring 7.0.10 treats wildcard If-None-Match as a normal safe-method read:
200/full body with Consultation; this is characterized, not overridden.
HEAD publishes no Consultation. MockMvc records the servlet entity; installed
Tomcat 11.0.27's Http11Processor uses its VOID_FILTER to suppress HEAD bytes on the
wire. Authenticated standalone wire verification remains unverified.

A birthday can change calculated Age while the governing DB counter remains
unchanged. The user explicitly deferred changing that conditional-request edge
case. This implementation does not claim version-only ETags solve time-dependent
representation freshness. Wire behavior is retained. Header and Party continue
to suppress Consultation for HEAD/304; the shared listener now applies that rule to At-a-Glance too.
The service does not compare versions or inspect conditional request headers for logging;
the shared listener uses the completed HTTP status. Non-HTTP service calls publish after commit.

## Consultation integration

The shared `ConsultationLogger`, immutable event and AFTER_COMMIT listener handle
all three reads. The service no longer resolves participants or constructs events. The event map
is `participantIdsByCategory`, since associated-record IDs need not identify Party rows. Enum iteration order is Respondent, existing
Applicant, Third Party, Employer; the Party GET does not add an Applicant merely
because an account association exists.

| Returned group | businessIdentifier | Identifier type/source |
| --- | --- | --- |
| Respondent, own contacts/restrictions/aliases/other information | `View Account Details - Respondent` | `RM_PARTY_ID`: Party PK already returned in the response |
| Third-party details | `View Account Details - Third Party` | `RM_THIRD_PARTY_CONTACT_ID`: actual contact PK |
| Employment details | `View Account Details - Employer` | `RM_DEBTOR_DETAIL_ID`: actual debtor detail PK |

These associated records are not invented natural-person Party IDs; do not infer
identities or person/organisation status from free-text names. The producer
operation/type choices were approved for this implementation. Existing Applicant
logging remains `View Account Details - Applicant`/`RM_PARTY_ID` for older endpoints.
Mappings are exhaustive, so a new category cannot fall through to Applicant.

Each integration call uses CONSULTATION, authenticated actor OPAL_USER_ID, the
single UTC event instant, existing authenticated IP/fallback and captured request
operation ID for safe failure diagnostics. IDs are distinct within their category;
equal numbers in different tables retain their identifier type. Alias names do
not create participants. Input maps/lists are defensively copied and empty groups
are removed.

Core-only success makes 1 external call; adding employer or third party makes 2;
adding both makes 3. Counts exclude library retries/consumer redelivery. Rollback,
failed preparation/query/permission/validation, HEAD/304 and events outside a
transaction make 0 successful-processing calls. Empty-data selection is tested at
shared logger level; it does not introduce an invalid empty-name 200 resource.

Listener fallbackExecution=false preserves the after-commit boundary. Publisher
false/RuntimeException is isolated per group: preserve 200/body/ETag, attempt
remaining groups, log only fixed operation and operation ID, and never reread the
account or wait for consumer storage. Events contain identifiers/metadata only;
application diagnostics exclude names, addresses, emails/telephones, DOB/NINO,
free text, payloads, credentials and raw exception messages.

## Temporary support, provider cutover and release limits

Personal development preparation is kept outside version control; the provisional
Party fixtures under `src/integrationTest/resources/db/account-details` remain
versioned for CI. The existing PostgreSQL 17 instance on 127.0.0.1:55432 and its
tmpfs data are preserved. The explicit
non-Flyway Party overlay adds only two nullable VARCHAR(35) columns, retains the
old three telephone columns/writer, and fails on existing/partial delivery.
Manual synthetic data extends the existing Header sample. Separate integration
contexts own their complete synthetic graphs in disposable PostgreSQL 17 Testcontainers;
they do not access the developer DB or modify old Header cleanup.

Provider package: PO-11803 and its associated Party insertion/publication writer
changes, owned by the DB team; named assignment and delivered revision are not supplied. It must coordinate the final two phone
columns, writer switch and old-three-column removal while preserving publication
signature/validation/ID generation, plus provider pgTAP/fresh/upgrade/model/LLD evidence.

Backend cutover must inspect the actual reviewed delivery, remove the Party
column overlay, recreate disposable DBs with real migrations and publish/seed
synthetic consumer graphs. Adapt PublicationQaParty and PublicationQaGraph/
PublicationQaGraphAssertions plus affected fixtures/tests to the final phone
columns before old columns are removed. Do not switch those consumers on the
current baseline or add dual-schema fallback. Rerun phone/identity/alias/optional/
version/access/logging assertions, publication success/rollback/cleanup and full
build. Record actual provider revision and evidence separately from provisional
results. Summary/Header production-view dependencies remain separate.

The user also approved strict Account read requirements despite broader existing
publication acceptance: missing Respondent forenames and organisation aliases
can currently be published. Such records fail this GET safely. Publication/backend
contract owners with business/FE must separately align Respondent-role validation
and decide treatment of existing incompatible records, preserving legitimate
Applicant/Minor Creditor and draft variants. No named assignment or official key
was supplied. Required follow-up evidence includes role-specific positive/negative
inputs, publication/rollback, existing-data treatment and representative Header/
Party consumer checks. This story neither tightens shared procedures nor claims
all existing published records are readable.

No production migration, dependency, secret, queue, environment variable, Helm
setting, normal-stack port or release-flag default changes. Deploy required DB
support before enabling the shared Account Details flag. No shared or production
DB has been modified. Recovery from an API rollout uses the existing false flag
and previous service artifact; coordinate any real provider rollback with its
owner. Reset of the disposable manual instance discards tmpfs data and requires
baseline/fixture reapplication; never reset existing developer data automatically.

## Acceptance criteria and verification

| AC | Implementation/evidence surface |
| --- | --- |
| AC1 | Full schema/mapper/HTTP body; exact account/relationship/Party/alias IDs; large IDs; all optional-group combinations; version/ETag |
| AC2/2.1/2.2 | Single account-only native query, account/role decoys, missing and duplicate Respondent associations (including five aliases), dangling/wrong-type target, authorization ordering and safe failures |
| AC3 | Controlled birthdays/leap/future/absent DOB and UTC-clock HTTP case |
| AC4 | Permission 6 in stored BU, wrong/missing permission 403, zero successful processing |
| AC5 | Disabled/unavailable separately, no account query/map/log |
| AC6 | Exact group/type/source/call/actor/time/IP, cross-type numeric identities, aliases, after-commit/rollback/no-transaction, preparation/SQL/HTTP failures and per-group publisher isolation |
| AC7 | Positive int64 account ID, retired-route 404, authentication, JSON success/Problem errors, conditional/HEAD/media boundaries |
| AC8 | Installed Java/JPA/MapStruct/UTC/OpenAPI/flag/producer/correlation patterns; no new framework |
| AC9 | This complete local supplement; canonical external save/readback remains unverified |
| AC10 | Unit/contract/native-PostgreSQL 17/HTTP tests, ownership annotations, style/full-build/coverage and required independent review; actual provider rerun pending |

Historical pre-alignment verification passed 334 Account/schema/advice unit tests and 200 Account
integration cases (including 84 Party HTTP/transaction, 14 Party repository and
7 manual-fixture safety cases), with no failures/errors/skips.
Main/Test/Integration Checkstyle passed. The exact command:

```bash
./gradlew processResources openApiGenerate compileJava \
  test --tests '*RespondentAccount*' --tests '*OpenApiSchemaValidatorTest' --tests '*OpenApiRequestBodyAdviceTest' \
  integration --tests '*RespondentAccount*IntegrationTest' \
  checkstyleMain checkstyleTest checkstyleIntegrationTest --no-daemon --console=plain
```

Full-build/coverage, manual setup and final-review evidence are recorded after
execution. Authenticated standalone functional/smoke, live logging consumption,
canonical LLD publication/readback, real-provider compatibility, human QA/SQL
review, CI/deployment and ticket closure are not inferred from local tests.

## Development setup verification — 26 November 2026

The existing `opal-account-details-dev-db` container/project was verified as
PostgreSQL 17.12 on 127.0.0.1:55432, with DB/role `opal-account-details-dev`.
Neither new phone column existed, the owned Header graph matched, and the new
fixture-owned IDs/CJS codes were unused. Its existing fixture mount was empty;
file-path invocations failed before executing SQL. Both explicit local files
then succeeded through psql stdin with ON_ERROR_STOP and single-transaction
execution, preserving the running container/data.

The joined sample remains account `900001` / relationship `900101` / Party `900011` / version `7`,
now with both new telephone fields, one saved alias, debtor `920301` and contact `920401`.
Both added columns are nullable VARCHAR(35). Flyway history remained 44 rows with
identical before/after fingerprint `8ab70dd44f0fd3bd12e996f2e964dcf2`.
These are local setup/SQL observations, not authenticated HTTP or real-provider
acceptance. No shared DB or normal Compose stack was changed.

## Account-only alignment verification — 2 December 2026 (before subsequent internal refactors)

The current account-only contract was rechecked against context revision
`5140a9fb28c83e6ea147ae9aeb1132fb86b401cb`, then implemented from rebased
Maintenance baseline `462800c16ba177bb4e5fc824d2114fdd02ada453`.

`./gradlew processResources --no-daemon --console=plain` passed. Generation and
compilation passed with the focused Account integration run; its only initial
failures were four logger formatting violations, corrected without suppressions.
`./gradlew build --no-daemon --console=plain` subsequently passed in 17m 45s:
996 unit tests passed; 836 integration cases passed, 15 existing opt-in Draft
Casefile broker cases skipped (`RUN_SERVICE_BUS_TESTS` not selected), zero
failures/errors. Party HTTP/transaction integration ran all 87 cases.
All configured Checkstyle/Jira checks, both local PostgreSQL fresh/upgrade
profiles and the maintained database framework controls passed.

Bundled and packaged OpenAPI resources match, with one Party path parameter,
no compound route and all 177 references internal/resolved. Existing generated
response models and schema shapes remain unchanged.

Private same-day verification passed 151 authenticated HTTP/audit assertions
against the rebuilt service and isolated real-table fixture. Disabled and
missing local flag checks returned correlated 404 Feature Disabled with no
personal body or new Consultation. Public `/`, `/health` and `/prometheus`
returned 200; health was UP. Maintenance was restored with the flag on. The
private guide and reusable collection now use the account-only route.

These results supersede the historical compound-route verification above.
Live broker-outage testing was not repeated; publisher false/exception and
rollback paths were verified by integration tests. Provider compatibility,
canonical external LLD publication/readback, FE consumer/documentation alignment,
human QA, CI and deployment remain outstanding; local checks do not establish
those external steps.

## Read-validation simplification verification — 2 December 2026

After separating validation and direct response mapping, duplicated read-side
field checks were removed in favour of existing database constraints and runtime
response-schema validation. `validate` retains only relationship/Party
type and unmapped source-data checks plus the dynamic future-DOB rule.

`./gradlew test integration --tests '*RespondentAccount*' checkstyleMain checkstyleTest checkstyleIntegrationTest checkTestJiraAnnotations --no-daemon --console=plain`
passed in 44s with Java 21: 960 unit and 207 Account integration cases passed,
zero failures/errors/skips; all selected style/metadata checks passed. These
include 37 response-schema contract cases, 12 targeted read-validator cases and
88 Party HTTP/transaction cases. Existing HTTP failures retain safe 500/no body/
no ETag/no Consultation behavior; missing fields, negative version, six aliases
and partial employment now explicitly prove schema-boundary failure. A new
employee-reference-only case verifies incomplete employment is not dropped.

Full build/database framework and standalone HTTP/audit evidence above predates
these internal refactors and was not rerun for this scoped Java-only change.
No schema, query, database, configuration, dependency or public API change was
made by this simplification. Earlier provider/canonical-LLD/consumer delivery
limitations remain; no external steps are inferred from the local checks.
