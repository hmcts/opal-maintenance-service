# Applicant Account At a Glance — Service LLD draft

This local service document covers PO-11777 and its approved response (GAP-001),
logging (GAP-002) and error (GAP-003) decisions. External Maintenance Service LLD
publication and alignment with unavailable common guidance remain unverified.
This file does not amend the logical specification, TDIA or Jira ticket.

## Operation and ownership

`GET /applicant-accounts/{applicantAccountId}/at-a-glance` takes one mandatory
String path parameter and no body. The identifier must represent a positive
PostgreSQL bigint. IDs remain Long in persistence and become Strings in the
response. The controller sets the quoted ETag from `creditor_accounts.version_number`;
a null or negative stored version fails safely rather than inventing a token.

`ApplicantAccountApiController` delegates to `ApplicantAccountSummaryService`
in a read-only transaction. The service requires Search and View Accounts in
at least one Business Unit, reads the summary, validates its generated JSON
against the bundled operation schema, and publishes the processing event.
The existing full Applicant GET and its logging lifecycle are unchanged.

The controller uses `release-1c-rm-account-details` and the existing false default.
Disabled/unavailable flags return the shared Feature Disabled 404 with no
account read or successful-processing event. No new configuration is required.

## Database contract and deployment

PO-11809 / [PR #438](https://github.com/hmcts/opal-maintenance-service/pull/438)
owns `public.v_applicant_accounts_summary`. The inspected revision is
`e88817de73f673b4f8ee7ece2910ce4885bf769f`, containing V1_83 and depending on
the V1_79/V1_80 telephone-column changes. These migrations are not added by
PO-11777. Deploy the compatible database foundation before enabling this endpoint.
A PR inspection is not merge or deployment evidence.

The JPA adapter uses a parameterized query anchored on raw Applicant associations:
`associated_account_id = applicantAccountId` and `association_type = 'Applicant'`.
It left-joins the view by `applicant_account_party_id`, preserving broken
associations instead of silently hiding them. At most two rows are fetched:
zero means missing; more than one means ambiguous; one with a missing view
projection means inconsistent data. Multiple Respondent joins also cause
ambiguity. The service never chooses an arbitrary first matching account.

The view supplies distinct Applicant creditor/relationship/party IDs and the
linked Respondent account/party IDs. Its `is_creditor` predicate matches both
the Respondent and creditor IDs in `order_terms`, without filtering active,
expired or completed terms. It does not multiply rows for multiple terms.

## Response contract

Required root properties are `respondent_account_id`, `respondent_account_number`,
`applicant_account_party`, `respondent_individual_details`, `is_creditor`.
`payout_status` is present exactly when `is_creditor` is true.

Applicant account party includes its relationship/account/party IDs, account
number, fixed party type `Applicant`, party details and address. Party details
contains its party ID, Boolean organisation flag and exactly one individual or
organisation object. Null stored organisation is returned as false.

An individual requires surname and returns forenames only when present, plus applicable title, DOB, derived Age
and restriction flag. Age is a response-only String of completed whole years,
using the injected server Clock and calendar-date arithmetic. Missing DOB omits
DOB/Age. An organisation returns only organisation name in its details object.
Address includes address line 1 and country ID as String, plus available optional
lines 2–5 and postcode.

Respondent individual details permits only title, forenames, surname and
restriction flag; only surname is required. A NULL Applicant or Respondent
forenames value is omitted independently, preserving a successful response for
surname-only parties. Respondent DOB or Age is never returned. Contact, third-party,
banking, aliases, restriction reason and organisation foreign reference are not
summary properties. Operation-owned generated schemas omit absent optional
fields and reject additional response properties.

Payout status contains exactly `payment_method` and `payment_hold`. Method is
`BACS payments` only when `pay_by_bacs` is true; otherwise `Cheque payments`.
Hold is always false, independent of stored `hold_payout`. This Boolean invariant
is enforced by mapping and tests; it is documented rather than represented by a
singleton Boolean enum/const because the installed generator emits invalid Java
for that construct. The wire type remains Boolean.

## Consultation logging

After response validation, capture an immutable identifier-only event with the
actor, UTC event time, normalized request IP and correlation ID while request
context is available. A separate `AFTER_COMMIT` listener invokes the existing
`LoggingService.personalDataAccessLogAsync` integration. It has no fallback
execution outside a transaction.

Exactly one payload is submitted for a successful response containing people:

| Field / returned subject | Value |
| --- | --- |
| businessIdentifier | `View Account Details` |
| category | `CONSULTATION` |
| createdBy | Authenticated user ID, type `OPAL_USER_ID` |
| Respondent | `respondent_party_id`, type `RM_PARTY` |
| Individual Applicant | Applicant `party_id`, type `RM_PARTY` |

Deduplicate `(type, ID)` pairs across both roles. An organisation Applicant still
produces a Respondent entry, not an organisation entry. No third-party contacts
or other creditors are logged because their personal details are not returned.
An empty subject set produces zero calls. Denied, invalid, failed and rolled-back
reads, including commit failure, produce no successful-processing submission.

If submission returns false or throws, preserve HTTP 200/body/ETag. Emit a fixed
application failure diagnostic containing the operation and correlation metadata,
never personal values, bank data, note text, amendment values or raw exceptions.
No new queue, retry or outbox is introduced; queue acceptance is not proof of
logging-service persistence. The shared library and Logging Service are unchanged.

## Error contract

| Condition | Status / detail |
| --- | --- |
| Invalid identifier | 400, existing safe parameter-validation handling |
| Missing/invalid authentication | Existing shared 401 |
| Missing view permission | Existing shared 403 |
| False/unavailable release flag | Shared Feature Disabled 404 |
| Missing Applicant association | 404 / `Applicant account not found.` |
| Ambiguous association or invalid stored representation/version | 500 / `An unexpected error occurred while processing your request` |
| Database resource failure, including transaction acquisition | 503 / `Opal database is currently unavailable` |
| After-commit logging false/exception | Preserve 200; safe diagnostic |

Errors use existing Problem JSON and correlation handling, contain no account
response or ETag, and do not expose raw storage/transport exceptions.

## Acceptance and verification ownership

| AC | Implementation / verification |
| --- | --- |
| AC1 | OpenAPI summary schemas, MapStruct mapper, schema-validated generated serialization, HTTP/ETag tests |
| AC2 | JPA adapter, service cardinality handling, real-view consumer tests including broken joins and term lifecycle |
| AC3 | Mapper tests for DOB omission, birthdays/leap years, BACS/Cheque and fixed false hold |
| AC4–AC5 | HTTP permission, authentication, false/unavailable flag and no-processing assertions |
| AC6 | Payload unit tests; real Spring transaction/HTTP tests for subject sets, after-commit, rollback, failure diagnostics and preserved 200 |
| AC7–AC8 | Existing response infrastructure and repository standards; unavailable external common guidance remains an evidence limitation |
| AC9 | This local service LLD draft; external target/publication remains pending |
| AC10 | Unit/integration reports and build output; skipped prerequisite-dependent cases must be disclosed |

Database consumer tests assume the separately owned view is present and report
an explicit prerequisite skip on the older checked-out schema. To verify them
before that foundation is merged, use a disposable validation copy containing
this application's exact source plus the three byte-verified upstream migrations;
never substitute a test-only approximation of the view or modify this branch's
migration history. Test rows are synthetic and transactional.

Required commands include `./gradlew processResources`,
`./gradlew openApiGenerate compileJava --no-daemon`, `./gradlew test`,
`./gradlew integration`, and `./gradlew build --no-daemon`. Functional/smoke checks
need a running compatible service. Report executed commands, actual source and
schema revisions, results and skipped checks in the handoff; these command names
are not execution evidence by themselves.

Application rollback removes the endpoint implementation without removing the
additive upstream view. Database recovery remains owned by its DB delivery.

## Review correction verification — 18 December 2026

On PR #441 baseline `8513fe1b5cabdf4ebf8d916307e0de1fe6cfd2f9`, make
forenames optional in both summary individual schemas while retaining required
surname and omission of NULL optional fields. Separate mapper and real-view
HTTP cases clear Applicant and Respondent forenames independently and verify
the other party's forenames remain present.

Before the schema correction, `./gradlew test --tests '*ApplicantAccountSummaryMapperTest' --no-daemon --console=plain`
failed only the two new cases (6 cases total). The real-view command
`./gradlew integration --tests '*ApplicantAccountAtAGlanceDatabaseIntegrationTest' --no-daemon --console=plain`
failed only the two new cases (11 total), each expecting 200 and receiving 500.

After correction, using Java 21 and disposable PostgreSQL 17:

- `./gradlew test --tests '*ApplicantAccountSummaryMapperTest' integration --tests '*ApplicantAccountAtAGlanceDatabaseIntegrationTest' --tests '*ApplicantAccountAtAGlanceIntegrationTest' --no-daemon --console=plain`
  passed in 32s: 6 mapper cases and 30 HTTP cases, zero skips/failures. This used
  a disposable validation copy with all 346 tracked application, test and build
  files byte-equal to the branch, plus only the three upstream migrations from
  revision `e88817de73f673b4f8ee7ece2910ce4885bf769f` identified above; their Git
  blob hashes matched upstream. No provider migration is added to this PR.
- `./gradlew build jacocoTestReport --no-daemon --console=plain` passed in
  18m 54s: 758 unit cases and 679 integration cases passed, zero failures/errors.
  The 26 integration skips comprise 11 view-dependent cases (all verified in
  the provider run above) and 15 existing Service Bus cases requiring dedicated
  broker configuration. Both database profiles and framework checks passed.
- `cmp build/openapi-bundled.yaml build/resources/main/openapi-bundled.yaml`
  and `git diff --check` passed. Generated summary getters mark forenames
  optional and surname required. Independent review found no blocking defects.

These checks used
`JAVA_HOME=/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home`.
There are no migration, configuration, dependency or authentication changes.
The existing functional/smoke, external guidance/publication, provider deployment
and human verification limitations below remain; the original ticket remains
**Not Agent Complete**. Functional/smoke checks require the compatible running
service and authentication setup described below and were not run here.

## Verification record — 17 December 2026

Application baseline: `200d040d3ecb981567f8bebb0d056760754fe26e` plus the
uncommitted PO-11777 working changes. Java 21; disposable PostgreSQL 17 via the
repository test infrastructure. No commit, staging or push was performed.

- `./gradlew build --no-daemon --console=plain` passed in 17m 49s, including
  OpenAPI generation/compilation, style checks, database verification and tests.
  Unit results: 755 passed, zero skipped. Integration results: 678 passed,
  24 skipped, zero failures. Nine skips require the upstream summary view;
  fifteen existing messaging cases require configured Service Bus infrastructure.
- In disposable validation copy `/private/tmp/po11777-foundation-1361tch7`,
  `JAVA_HOME=/opt/homebrew/Cellar/openjdk@21/21.0.11/libexec/openjdk.jdk/Contents/Home ./gradlew integration --tests '*ApplicantAccountAtAGlanceIntegrationTest' --tests '*ApplicantAccountAtAGlanceDatabaseIntegrationTest' --no-daemon --console=plain`
  passed in 29s: 28 passed, zero skipped/failures. The copy contained this final
  application source and the three missing migrations from the PR revision
  recorded above, verified against upstream Git blob hashes. No upstream
  migration was added to this branch.
- `git diff --check` passed. Independent agent review found no outstanding
  blocking findings; affected HTTP/database verification was repeated after
  the transaction-acquisition error correction.

Functional and smoke commands were not run: they require a configured running
service and compatible database. Run `./gradlew functional` and
`./gradlew smoke` against that environment, expecting the existing health,
Prometheus and application smoke assertions to pass. Verify the new endpoint
with the release flag enabled, authenticated permitted user and seeded account;
expect the documented response/ETag and one after-commit processing submission.
The fifteen messaging skips additionally require the existing Service Bus test
configuration; expect successful publication/consumption and broker assertions.

Common and Backend Definitions of Done apply. Database consumer compatibility
has real-view evidence; database schema/routine modification, migration naming,
new database-owned pgTAP assertions and routine LLD publication are not applicable
to this application-only change because it creates or changes no database
object. The database foundation retains its separate delivery ownership.
Dependency changes, new configuration/secrets, CVE suppressions and external
Logging Service changes are not applicable because none are introduced.

Status: **Not Agent Complete**. AC9 external service LLD publication and
AC7–AC8 alignment with unavailable common guidance remain unverified; publish
the scoped service documentation to the authoritative location and verify it
against that guidance. Environment-dependent operational checks above also
remain pending. Human review, QA, deployment and ticket closure are unverified.

## Draft pull-request content (not submitted)

### Jira link

[PO-11777](https://tools.hmcts.net/jira/browse/PO-11777)

### Change description

Add the Applicant account at-a-glance GET with operation-specific OpenAPI
schemas, controller, transactional service, summary-view repository and mapper.
Enforce the approved response, ETag, permissions, feature flag, errors and
after-commit personal-data processing contract. The AC mapping above identifies
implementation and verification ownership, including incomplete external evidence.

### Testing done

Use the exact commands, environments and results in the verification record above.

### Human verification and limitations

External LLD publication, unavailable common guidance, operational checks,
Service Bus prerequisites, two-reviewer approval and applicable QA remain pending.
No change has been committed or submitted as a pull request.

### Breaking change

Additive endpoint. Deploy PR #438's compatible view before enabling it. Existing
full Applicant GET behaviour is preserved. No migration, dependency, configuration
or shared logging-library change is included; rollback removes this application
endpoint while retaining the upstream additive view.

### Security Vulnerability Assessment

The endpoint reuses authentication, account-view authorisation and feature gating.
Identifiers are validated and bound as query parameters. Explicit response
allowlists and schema validation exclude unrelated personal/bank/contact data.
Logging records only represented individual-party IDs after a successful commit;
failure diagnostics exclude raw exceptions and personal values. Denied and failed
reads produce no successful-processing event. Tests cover these boundaries.
No dependencies or CVE suppressions were changed; no new vulnerability exception
is requested. External platform/security assessment is not claimed.

### Checklist

- [x] Scope, AC mapping, documentation, automated tests and agent review recorded.
- [x] Deployment, rollback, sensitive-data handling and security assessment recorded.
- [ ] External evidence and environment-dependent checks completed as listed above.
- [ ] Two human reviewers and applicable QA approval obtained.
- [ ] Commit convention checked: no commit exists for these working changes.
