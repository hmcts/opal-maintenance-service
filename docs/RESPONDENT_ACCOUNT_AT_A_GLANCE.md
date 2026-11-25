# Respondent Account At a Glance

This is the local Maintenance Service LLD supplement for the backend implementation
on branch `PO-11776`. It has not been published to or read back from Confluence.
The backend currently integrates with the provisional development fixture; final
DB compatibility has not been verified.

## Contract and operation

`GET /respondent-accounts/{respondentAccountId}/at-a-glance` accepts one positive
BIGINT account identifier. It has no request body or journey query parameters.
The governing `respondent_accounts.version_number` is returned as a quoted ETag;
no version is added to the response body. Account, party, relationship, country
and Central Authority IDs are decimal strings in JSON, following the logical API
and the user's decision on 25 November 2026. This preserves every BIGINT digit
through browser JSON parsing, whose numeric precision is smaller than BIGINT's
range. SQL, entity and projection identifiers remain `Long`, with
owning Business Unit remaining `Short`. MapStruct generates conversion at the
response boundary; optional null IDs remain omitted. The request path remains a
positive int64 binding and ETag remains the quoted governing version.

`RespondentAccount.yaml` owns this operation and its projection schemas.
`CommonObjects.yaml` remains unchanged because creation/full-detail objects have
different fields and requiredness. The separate Applicant individual projection
cannot contain DOB, Age, aliases, restriction reason or banking. Optional scalar
values are omitted when absent. The entire `enforcement_status_summary` is
explicitly null, as required by its `const: null` schema.

The response contains Respondent identity/name, DOB and derived Age, restriction
flag, five address lines/postcode/country and primary email; linked Applicant
identity/account number, individual or organisation name, individual restriction
flag; comment and Authority references. The Applicant has no address, contact,
bank or third-party data. Age uses completed years on the current UTC
server date through the injected Clock, and is omitted without DOB. Neither Age
nor enforcement information is stored or calculated by SQL.

The controller delegates to a read-only service transaction. The Spring Data
repository exposes only the bound native summary query, with no CRUD methods.
Its read-only `RespondentAccountEntity` maps the existing `respondent_accounts`
root and its real primary key. The query reads `public.v_respondent_accounts_summary`
into a typed `RespondentAccountSummaryProjection`; the view is not mapped as an
entity with an assumed unique account ID. Explicit SQL aliases match the
projection getters, and `RespondentAccountSummaryMapper.toResponse` maps that
projection directly into the API response, without an intermediate DTO.
PostgreSQL integration assertions cover every selected alias, BIGINT values
above the INTEGER range, SMALLINT and calendar dates.

At most two projection rows are loaded: no row returns 404, and multiple rows
fail safely with 500 instead of selecting an arbitrary Applicant or Authority.
The integration suite verifies that distinct relationships for the same account
remain distinct and that the query stays bounded. This remains the backend's
ambiguity policy for the current consumer contract. MapStruct prepares the
response before any Consultation event is raised.

The service returns 404 for an empty result, then checks the first projection's
owning-BU permission before rejecting multiple rows or a missing
governing version. It maps the unique, versioned row after those checks succeed.
This preserves 403 precedence for denied reads and avoids mapping an ambiguous
result. Normal publication creates one Respondent and one
Applicant association, plus an optional Authority; the view is expected to join
those into one summary. Multiple summary rows are an unexpected integrity/result
shape failure, not a normal UI state.

The Applicant object is mandatory. Both individual projections require forenames
and surname; the Respondent address requires line 1 and country ID. Applicant
Party ID, account ID/number/type, Party details and its organisation flag are
required. Individual and organisation detail branches are mutually exclusive;
an organisation requires its name. A null stored organisation flag represents an
individual and is returned as false. An optional Central Authority ID requires
its corresponding name; the name must be omitted without that ID. Title, DOB/age,
restriction flags, email, additional
address lines/postcode, country label and Applicant relationship ID remain
optional.

`RespondentAccountResponseValidator` validates the mapped response against the
compiled, packaged OpenAPI schema before identifiers or Consultation events are
prepared. Incomplete stored data produces a safe 500 with no ETag or Consultation
publication. Validator diagnostics, response values and exception causes are not
propagated. A missing Respondent still returns 404. Reusing the schema preserves
conditional rules without a second handwritten set of mandatory-field checks;
it adds serialization of the small response before the normal HTTP serialization.

## Release and access

`RespondentAccountReadExceptionHandler` restores the documented 406 response for
unsupported response formats on the At-a-Glance GET/HEAD route after the
common-library upgrade changed it to 400. It explicitly lists supported read
paths because negotiation can fail before controller selection. Unlisted paths and
methods delegate to the shared handler. Problem Details retain fixed safe
messages and the shared factory's correlation fields.

The existing `@FeatureToggle` mechanism checks `release-1c-rm-account-details`
once at the HTTP operation boundary, before entering the read service. Its
unavailable-value fallback is false. Disabled/unavailable evaluations return
the shared 404 Feature Disabled problem without querying the account or logging
a successful Consultation. Authentication still applies to the route.

Search and View Accounts uses permission ID 6. This was verified read-only in
`opal-user-service`'s `Permissions.java` at
`7d746d90ca5d532bd67374887b56ad14a0b9ebfc`; the inspected file was clean.
The backend resolves the owning BU from the stored projection and uses the
existing `MaintenanceUserService` to require permission 6 in that BU. Permissions
from another BU or domain do not grant the requested account read. Restriction
flags affect the returned summary and add no new access entitlement.

The default flag value and supplied local flag file are false. There is no
dependency change, second flag, bank-view requirement or permission-data migration.
Actual environment flag configuration, user-role assignment and rollout are
external delivery steps; none is claimed complete here.

## Consultation logging mapping

The event contains only actor/time/IP/correlation metadata and selected live
Party identifiers. The listener uses the existing asynchronous
`LoggingService.personalDataAccessLogAsync` boundary. It has no consumer wait,
new queue, business retry or delivery guarantee.

The service passes the Respondent Party ID from the projection, together with
the prepared response and actor/time metadata, to
`ConsultationLogger.logConsultation`. The logger reads the Applicant Party ID
from the validated response and converts its decimal string to the `Long` ID
used by the audit event. Its private participant selection groups the returned
personal data by the event's own `ParticipantCategory` enum and publishes the
internal event only for nonempty groups.
`RespondentAccountPersonalDataEvent.partyIdsByCategory` makes that map immutable
and deduplicates each group. The listener's `onPersonalDataAccess` method converts
the event into the shared logging DTO after commit. This retains the maintained
Draft Casefile event/listener pattern; live Party IDs remain distinct from Draft
Casefile identifiers. The logger does not require a persistence projection or
a copy of its personal fields.

| Logging field | Mapping |
| --- | --- |
| `createdBy.identifier` | Authenticated `UserStateV2.userId`, decimal string |
| `createdBy.type` | `OPAL_USER_ID` |
| `category` | `CONSULTATION` |
| `businessIdentifier`, Respondent group | `View Account Details - Respondent` |
| `businessIdentifier`, Applicant group | `View Account Details - Applicant` |
| `createdAt` | Server Clock instant, transferred in UTC |
| `ipAddress` | Existing `X-User-IP`/authentication-details resolution, then the actual request remote address if unavailable |
| `individuals`, Respondent group | Projection `respondent_party_id`, type `RM_PARTY_ID` |
| `individuals`, Applicant group | Projection `applicant_party_id`, type `RM_PARTY_ID` |
| Application failure correlation | Captured operation ID, without personal values or raw exception text |

Select groups from the actual response, rather than account association alone.
Respondent name/DOB/restriction information, address or contact data selects its
Party record. Returned Applicant individual details select the Applicant Party
record. Applicant contact details are excluded, so a stored Applicant email does
not select a logging group. Organisation name alone does not select an individual
Consultation. A returned personal projection without its corresponding Party
identifier fails response preparation rather than silently losing the event.
Authority organisational names and references do not add an individual group.

| Representative returned data | Endpoint integration calls |
| --- | --- |
| Respondent personal data and individual Applicant personal data | 2: Respondent, then Applicant |
| Respondent personal data and organisation Applicant, including one with a stored email | 1: Respondent |
| Missing Applicant or other mandatory response data | 0; safe 500 |
| No identifiable individual's data in either projected group | 0; mapper boundary verified separately, incomplete HTTP summaries fail 500 |
| Invalid, denied, disabled, failed or rolled-back read | 0 |

Within each group, identifier type/value pairs are unique and copied into an
immutable event. The same Party in two roles retains one entry in each role.
Counts above mean endpoint calls to `personalDataAccessLogAsync`, excluding any
publisher retries or downstream redelivery.

The internal event is raised only after mapping, response validation and identifier selection succeed.
`AFTER_COMMIT` with `fallbackExecution=false` delays external publication until
the surrounding read transaction commits. A read transaction that later rolls
back, or an event raised outside a transaction, makes no external call.
Publication returning false or throwing preserves the successful account response
and attempts the remaining group. Failure diagnostics contain the fixed operation
name and operation ID; they omit names, address/contact/bank values, DOB/NINO,
comments/notes, payloads and exception text. Logging failure never repeats the read.

## Evidence and unresolved source differences

The original implementation baseline was Maintenance
`d132d34ee7dc5a072f38b7dbd403b7d5d5725a5d`. The selected ticket and
`output/tech-design-ia-v5.md` were inspected in context revision
`414a4576aae474050555b9114e1f38e3da3a3142` with those files clean.
The Applicant-contact correction uses the rebased PO-11776 commit `cfbd049` on
master `18d57b1` and the refreshed context revision identified below.
The ticket's Age evidence citation remains unchanged at the user's request;
the completed-years requirement is implemented directly.

- On 1 December 2026 the user confirmed the refreshed logical API's explicit
  exclusion of Applicant contact details. Context commit
  `6cb3529a7d945fdfb0031cb973cae40bacd68a36` aligns both the approved PO-11776 copy
  and its v2 draft with that contract. This supersedes the 25 November decision
  to include Applicant email under the earlier ticket wording. The Applicant
  summary remains mandatory, but omits its entire Contact details object even
  when an email is stored. The Respondent's own primary email remains included.
  The repository query no longer selects Applicant email; existing DB-view
  columns and applied migrations are unchanged. Updating local ticket copies
  does not establish publication to Jira or external LLD acceptance.
- The original captured API page allowed permission in at least one BU. The FE
  summary ticket's AC3 explicitly requires the account's owning BU, consistent
  with v5's access guidance and this implementation. On 25 November 2026 the
  user approved retaining that check and aligning the local logical API export:
  resolve the owning BU from the stored account and return 403 when the required
  permission is absent there. Live Confluence publication remains unverified.
- JSON wrappers, SQL aliases and row multiplicity remain explicit consumer
  choices. The source API's schema/example placeholders do not establish
  DB-team agreement to those physical projection choices. The public string-ID
  representation is the user-approved API boundary; it changes no SQL types.

The DB team owns the real view and its migrations, joins, types, optional
relationships, multiplicity and SQL verification. The linked work package is
`rm/account-details/tickets/v2/db/db-v-respondent-accounts-summary-v2.md` in the
context checkout; a named assignment and actual delivery revision have not been
supplied. It must deliver a reviewed output catalogue and pgTAP/migration evidence.
BE integration then reconciles this repository/mapping, replaces the fixture
with actual Flyway delivery, seeds real synthetic account relationships, and
executes the endpoint scenarios again. Until then, the provisional SQL under
`src/integrationTest/resources/db/account-details` remains versioned so CI can
run the backend integration tests. These fixtures are not Flyway migrations.
The isolated personal development setup is kept outside version control.

## Acceptance Criteria and verification

| AC | Implementation and evidence |
| --- | --- |
| AC1 | OpenAPI, controller, JPA projection, MapStruct, schema-backed required-response validation and HTTP success/field assertions; provisional DB only |
| AC2 | Controlled Clock; birthday/leap-year/no-DOB mapper tests, explicit null enforcement and packaged schema checks |
| AC3 | Verified permission 6; successful, missing-permission and other-BU HTTP scenarios |
| AC4 | Actual shared aspect/API with mocked LD SDK; separate disabled and unavailable-fallback cases assert zero reads/logging |
| AC5 | Complete mapping above; exact role/identifier counts, metadata, privacy, incomplete-summary rejection, rollback/outside-transaction and publication-failure checks |
| AC6 | HTTP success, malformed/nonpositive/overflow ID, unauthenticated, denied, absent, media-type, database/timeout/preparation/ambiguity cases |
| AC7 | Existing transaction/logging/feature libraries, generated OpenAPI, native persistence widths, string API IDs, UTC/calendar dates and MapStruct; no dependency changes |
| AC8 | This local LLD supplement; external Maintenance Service LLD update/publication and readback remain unverified |
| AC9 | Mapper, listener, packaged response contract and PostgreSQL HTTP integration suites; final results recorded below |

All endpoint integration tests use a separate PostgreSQL 17 Testcontainers
database. Flyway applies the real baseline first; a transactional `BEFORE_TEST_CLASS`
fixture creates the provisional view afterward. The test-owned backing table is
reset and seeded per scenario. Tests never connect to the manually started DB.
The normal Testcontainers lifecycle disposes of their target.

No migration-specific DB-04 assertions are introduced because this change adds
no production migration or delivered database contract. pgTAP continues to own
production DB verification; fixture-backed HTTP results do not replace it.

## Delivery status

Initial implementation verification on 24 November 2026 used Java 21.0.9,
Gradle 9.9.1 and disposable PostgreSQL 17.12. The repository refactor was verified
on 25 November with the same toolchain, as recorded below. These are historical
results; they do not establish verification of later corrections.

| Command/check | Result |
| --- | --- |
| `./gradlew processResources openApiGenerate compileJava --no-daemon` | Passed; generated response/interface and MapStruct compiled |
| `./gradlew test integration --tests '*DraftCasefilePublicationFailureIntegrationTest' --tests '*RespondentAccountGetIntegrationTest' checkstyleMain checkstyleTest checkstyleIntegrationTest checkTestJiraAnnotations --no-daemon` | Passed: 701 unit tests; 33 focused integration tests, no failures/skips; style and metadata passed |
| `./gradlew build --no-daemon` | First attempt completed DB checks and full integration successfully, then failed on two style violations; both were corrected |
| Application build rerun below | Passed in 2m 33s: 701 unit tests; 665 integration cases, 650 executed successfully and 15 broker cases disabled; zero failures/errors |
| Database checks from the first build | Both fresh profiles and all eligible predecessor checks passed: 16/16 non-live-dev and 15/15 non-live; cleanup confirmed for owned targets/volumes |
| Native DB regressions from the first build | Contract, parent-transition, framework, profile and selection tasks passed |
| Reuse of DB results | All 139 recorded input hashes still matched after the final build; no SQL/framework input changed |
| Bundle/package checks | Bundled YAML matched the main resource and boot JAR bytes; generated names were scoped correctly; development SQL was absent from the application JAR |
| Flag/configuration | Tracked local flag evaluates false by default; optional development Compose validates; Git whitespace checks passed |

Exact final application build command, excluding only the unchanged database
stages whose passing evidence was retained:

```bash
./gradlew build -x dbUnitTest -x dbUnitTestContractTest -x dbUnitTestParentTransitionFrameworkTest -x dbUnitTestFrameworkTest -x dbUnitTestProfileTest -x dbUnitTestSelectionTest --no-daemon
```

The DB evidence is under `build/reports/dbUnitTest`; the first non-live-dev run
was `1795527778577-b03202e4-f231-4196-b82e-fdb3071e64cf` and the non-live run was
`1795528015227-9996c1bb-05b2-45ba-a998-44f941106be2`. They took 236.584s and
191.269s respectively. No trustworthy PR comparison ref was supplied, so the
maintained framework conservatively replayed every profile-eligible contract;
the DEV-only seed was excluded from non-live. This is baseline SQL evidence,
not production-view compatibility evidence.

One intermediate application build rerun hit a disposable-PostgreSQL
authentication failure while starting the existing publication-failure test
class. All four methods subsequently passed in isolation, and the final complete
integration run passed. Its precise setup/cache cause was not established and
no unrelated publication/test-framework code was changed. Non-sensitive totals
and report hashes were retained under ignored `.account-details-dev/verification/`.

The 15 skipped scenarios belong to existing publication/consumer broker suites
guarded by `RUN_SERVICE_BUS_TESTS=true`. Their dedicated broker/test-queue setup
was unavailable; none belongs to this endpoint. Standalone `functional`/`smoke`
commands and an authenticated manual GET against a deployed environment were
not run because a deployed feature-enabled target and appropriate role assignment
were not supplied. HTTP/permission/error coverage for this read and the existing
live operational endpoint probes passed in integration. Real logging-consumer
persistence, role assignment, performance of production joins and environment
rollout remain unverified external scenarios.

The Spring Data repository refactor on 25 November preserved all 34 selected
source columns and their order. It removed the custom EntityManager/Hibernate
query implementation, explicit scalar registrations and handwritten Tuple
mapping. The existing account root supplies JPA identity; interface projections
retain separate view rows and MapStruct generates the summary DTO mapping.
The DB ticket, production migrations, fixture SQL, API contract, dependencies
and deployment configuration were not changed by this refactor.

Refactor verification:

- `./gradlew test integration --tests '*RespondentAccountGetIntegrationTest' checkstyleMain checkstyleTest checkstyleIntegrationTest checkTestJiraAnnotations --no-daemon`
  passed: 701 unit tests and 31 endpoint integration cases, with zero failures,
  errors or skips; style and metadata checks passed.
- The application build command above passed in 2m 32s: 701 unit tests and 667
  integration cases, with 652 executed successfully, the same 15 existing broker
  cases disabled, and zero failures/errors. All 31 endpoint cases passed in the
  complete run. Disposable PostgreSQL reported 17.12.
- The two additional PostgreSQL scenarios verify all selected aliases and their
  generated DTO mapping, BIGINT values above INTEGER range, SMALLINT, calendar
  dates, nullable fields through the existing scenarios, and the two-row bound
  while retaining distinct relationships for the same account.
- The unchanged database stages reused the passing evidence above; all 139
  recorded SQL/framework input hashes matched before this build. No database
  object or production SQL contract changed, so no new pgTAP assertion is needed.
- Refactored entity, projection, repository and generated mapper classes are in
  the boot JAR; development fixture SQL remains absent. The new JPA mapping also
  passed startup in the other application integration contexts.

String-ID verification on 25 November 2026 followed the user's approval of
decimal string response identifiers and an explanatory mapper comment:

- Before changing production code,
  `./gradlew test --tests '*RespondentAccountSummaryMapperTest' --tests '*RespondentAccountResponseContractTest' --no-daemon`
  ran 20 cases with eight expected assertion failures: two serialization cases
  emitted numbers and six schema cases incorrectly accepted numeric identifiers.
- `./gradlew integration --tests '*RespondentAccountGetIntegrationTest.preservesBigintIdentifiersAsStringsThroughPostgresqlAndHttp' --no-daemon`
  then failed both expected string-type assertions against the unchanged numeric
  response. Both precision-boundary values reached PostgreSQL and HTTP successfully.
- After the response schema change, the application build command above passed
  in 2m 38s: 709 unit tests and 668 integration cases, with 653 executed
  successfully, the same 15 broker cases skipped and zero failures/errors.
  All 32 endpoint cases passed, including exact strings for `9007199254740993`
  and `9223372036854775807` at all six ID positions. Optional-ID omission,
  ETag, request validation, authorization and Consultation metadata also passed.
- All six generated response getters are String; the generated mapper performs
  null-guarded Long-to-String conversion. The SQL projection and service DTO
  remain Long-based. The explanatory comment is at the response mapper boundary.
- All six bundled schema properties are strings, and the build bundle, main
  resource and boot-JAR bundle match byte-for-byte. All 139 native DB-check
  input fingerprints remain unchanged; no database object or SQL contract changed.

This changes the unreleased endpoint's JSON identifier types from numbers to
strings. Consumers must follow the logical string-ID contract; the release flag
remains disabled by default. No deployed consumer compatibility is claimed.

A fresh read-only review reconstructed the actual six-file working-tree delta
from the saved pre-change snapshot and found no changed-code defects or
advisories. It independently checked source/report hashes, compiled String
getters, packaged classes and bundled-schema byte equality. It inspected the
passing reports without rerunning the suites. The requiredness correction, real
view, external publication and deployed compatibility remain separate limits.

The retrospective also identified permissive Applicant/nested response
requiredness. The subsequent correction below resolves that backend gap.

### Required-response correction — 25 November 2026

The user authorised working through the remaining TODOs. The resource contract
now requires the Applicant and the nested data described above. Invalid summaries
are rejected before Consultation selection/publication; optional fields remain
optional. No production migration, DB ticket, dependency or shared validator was
changed. The fixture deliberately permits incomplete rows to test safe failures.

Before production changes, the focused mapper/contract command below ran 44
cases with 19 expected assertion failures. The endpoint command ran 44 cases
with 12 expected assertion failures: 11 incomplete rows returned 200 and the null
organisation flag was omitted. There were no compilation/setup errors in those
final RED runs.

```sh
./gradlew test --tests '*RespondentAccountSummaryMapperTest' --tests '*RespondentAccountResponseContractTest' --no-daemon
./gradlew integration --tests '*RespondentAccountGetIntegrationTest' --no-daemon
./gradlew build -x dbUnitTest -x dbUnitTestContractTest -x dbUnitTestParentTransitionFrameworkTest -x dbUnitTestFrameworkTest -x dbUnitTestProfileTest -x dbUnitTestSelectionTest --no-daemon
./gradlew test --no-daemon
./gradlew checkstyleTest --no-daemon
```

The initial application build passed in 2m 40s: 734 unit tests, 680 integration cases
(665 passed, 15 existing broker-gated skips), all 44 endpoint cases, configured
Java style, Jira metadata and packaging checks. The Authority numeric-ID fixture
was subsequently tightened to provide its required name so that rejection tests
only the ID type. All 734 unit tests passed again in 13s; production/integration
sources did not change after the build. Test style was rechecked separately.

Generated models contain the required `@NotNull`/`@Valid` annotations. The original
bundle retains the Applicant conditional branches and authority-name dependency,
and its packaged main-resource/boot-JAR copies match byte-for-byte. All six ID
properties remain strings, and the provisional SQL remains absent from the JAR.
All 139 inputs to the retained native database checks still match their recorded
fingerprints; no DB-owned contract changed in this correction.

A fresh read-only review independently matched the original reviewed delta,
325 source fingerprints, JUnit totals, generated annotations, packaged schema
bytes and both native DB profiles' 139 input fingerprints. It found one P2:
Authority name was accepted without an ID, contrary to the common object rule.
The regression failed at both contract and PostgreSQL/HTTP boundaries before
adding the reverse conditional. No other findings or advisories were raised.
The complete Authority pair and neither value are also covered as valid cases.

The single review fix pass completed RED→GREEN: 46 focused unit cases had one
expected failure for the orphan name, and 45 HTTP cases had one expected 500/200
failure for the same data. After adding the reverse condition, the full
application build command above passed again in **2m 42s**: **736 unit tests**,
**681 integration cases (666 passed, 15 existing broker-gated skips)** and
**all 45 endpoint cases**. Configured style, Jira metadata and packaging checks
passed. The final bundle/resource/boot-JAR schema copies match byte-for-byte and
retain both Authority conditions. That checkpoint's receipt fingerprints all
325 source files; the later exception-order change is verified separately below.

No production summary view was found in the current migration tree. Connection
discovery found no active workspace connections; the available Atlassian
integration is disabled by the workspace administrator. Therefore real-view
verification, external LLD/live API publication and deployed consumer/logging
verification remain open. Azure access is still the previously recorded
dependency; it was not re-requested or presumed granted.

### Exception ordering — 25 November 2026

The user approved checking permission from the projection, rejecting duplicate
summary rows and separately checking its version before mapping. The
`firstOrNotFound` helper handles only the initial empty-result/first-row lookup.
The authorised and denied duplicate-result HTTP scenarios now assert that no
projection mapping occurs; they retain safe 500/403, no ETag and zero Consultation
calls. Both assertions failed before the reorder (46 endpoint cases, two expected
interaction failures, zero errors). No SQL, schema or API-shape changes apply.

```sh
./gradlew test integration --tests '*RespondentAccountGetIntegrationTest' checkstyleMain checkstyleTest checkstyleIntegrationTest checkTestJiraAnnotations --no-daemon
```

The command passed in 29s: all 736 unit tests and 46 endpoint integration cases,
with zero failures/errors/skips, all three selected style checks and Jira metadata
validation (352 integration methods and 48 functional cases). The first run's
variable-usage-distance style finding was fixed by making the authorised user
final, then the complete command passed. The user's existing controller changes
were preserved. The unrelated integration classes, native DB suites and external
functional/smoke checks were not rerun for this ordering-only change; the earlier
full-suite results remain historical evidence. No configuration, migration or
deployment change is needed; the existing production-view and external
publication/deployed verification prerequisites remain open.

After the user's helper extraction, the existing denied-ambiguity scenario
reproduced a 500 instead of 403 (45 passed, one failure). The approved helper split
restores authorisation before both integrity checks, while preserving the helper
and checking the projection's version before mapping. The same full-unit,
endpoint/style/metadata command passed again in 26s: 736 unit tests and 46 endpoint
cases, zero failures/errors/skips. Source self-review found no further defect and
the user's controller changes remain untouched. A dedicated null-version HTTP
scenario is not claimed because the fixture version is NOT NULL; that guard's
ordering was reviewed in source.

### Logging terminology alignment — 25 November 2026

At the user's request, the Consultation mapper became the participant resolver,
`identifiers` became `resolve`, `Subject` became the event's own
`ParticipantCategory`, `partyIdsBySubject` became `partyIdsByCategory`, and
`onConsultation` became `onPersonalDataAccess`. Service wiring and existing unit/
integration references were updated, including the resolver test class/file.
The Draft Casefile enum is not reused.

Existing test references were updated first; compilation rejected the absent new
types/methods before the production renames. No naming-only tests were added.
The full-unit/endpoint/style/metadata command above then passed in 32s: 736 unit
tests and 46 endpoint cases, zero failures/errors/skips. The renamed resolver and
test are compiled, and the old class files are absent. A source-equivalence check
confirmed that all seven affected Java files changed only by the agreed names
and line wrapping, with identical string literals. The user's controller and
DraftCasefileService edits were preserved. Selection, ordering, deduplication,
after-commit publication and failure behaviour are unchanged, as are the shared
`CONSULTATION`, `RM_PARTY_ID`, `OPAL_USER_ID` and operation-name values. Source
self-review against the established pattern found no further issue. Full unrelated
integration/native DB, packaging and external functional/smoke checks were not
replayed for this naming-only refactor; the existing delivery limits still apply.

Code/contract self-review used the repository review and implementation
guidelines. The initial explicit-null serialization, narrow Applicant projection,
timeout mapping, request-IP fallback and style findings were corrected and
retested. Refactor review covered account-root identity, projection aliases and
types, bounded reads, duplicate detection, transaction completion, API behaviour,
packaging and the existing privacy boundaries. No further changed-code defect
was identified; the delivery gaps below remain.

**Not Agent Complete.** Real DB view delivery/reconciliation, external
Maintenance Service LLD/live-source publication and deployed consumer/logging
verification remain outstanding. This document describes
the local implementation and provisional evidence, not verified DB-team delivery,
Confluence publication, role assignment, release configuration or deployment.

### Applicant-contact correction verification — 1 December 2026

On rebased PO-11776 commit `cfbd049` plus the correction, Java 21.0.9 and Gradle
9.9.3 ran `./gradlew build --no-daemon --console=plain` successfully in 17m 59s.
All 790 unit tests and 678 executed integration cases passed; the same 15 optional
broker cases were skipped. All 48 endpoint integration cases passed. Both fresh
database profiles, 16/15 eligible upgrade scenarios and the native framework,
contract, profile, selection, style and Jira metadata checks passed without task
exclusions. The packaged/generated Applicant schema omits Contact details while
the Respondent email mapping remains. Real DB-provider compatibility and external
LLD publication/readback remain unverified as described above.
