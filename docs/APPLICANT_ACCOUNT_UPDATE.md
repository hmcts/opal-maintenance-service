# Applicant account update: mocked database delivery

`PATCH /applicant-accounts/{applicantAccountId}` is implemented by
`ApplicantAccountApiController.updateApplicantAccount`,
`ApplicantAccountUpdateService` and transactional `ApplicantAccountUpdater`.
It accepts the String account ID, quoted `If-Match` version and one
`applicantDetails` form. Its success response is the full Applicant GET shape,
with a matching numeric root `version` and quoted ETag.

## Persistence and entity boundary

This delivery deliberately mocks the database. It reuses the existing
`ApplicantCreditorEntity`, `ApplicantPartyEntity`, `ApplicantRelationshipEntity`,
`ApplicantAliasEntity` and `ApplicantThirdPartyEntity` read mappings through
`ApplicantAccountUpdateState`. No duplicate JPA table mappings or migrations are
introduced, and the existing immutable mappings are not made writable.

`ApplicantAccountUpdateDataSource` is the adapter to implement for real database
delivery. Its Java methods are not guessed SQL procedure signatures. Within the
updater's transaction it must lock and resolve the account, initialise audit,
apply the domain `ApplicantAccountEdit`, allocate child IDs, flush, finalise
ACCOUNT_DETAILS audit and advance the governing version atomically. Return
saved entity projections and the identifiers of individuals actually changed.
Missing/ambiguous amendment mappings must fail the transaction. Timestamp rules,
database rollback and temporary-snapshot cleanup remain real-adapter acceptance
requirements, not claims established by a Mockito adapter.

The default adapter throws an unavailable exception, producing HTTP503. It does
not fabricate a successful save. Tests replace it with Mockito and exercise the
real HTTP, security, mapping and Java transaction paths. They verify audit call
order and no Alteration publication on rollback; they cannot verify changes to
physical rows when the database operations are mocked.

## Permissions and unresolved policy

Maintenance permission7 is checked in the stored account's owning Maintenance
Business Unit. Read permission6 and banking-view permission11 do not substitute
for maintenance authority. The DB team's replacement permission is not assigned
an invented ID or automatically accepted alongside7.

`ApplicantAccountUpdatePolicy` is a separate required adapter for the unresolved
bank-write entitlement, optional-field omission/removal semantics and disputed
DOB/non-UK banking validation. It validates the edit and returns response bank
visibility. Its default throws unavailable before audit/mutation. Tests mock
this policy explicitly; a mock returning true is not an approved banking policy.

The generated shape currently excludes explicit JSON nulls and server-owned
fields. Optional omissions are passed as absent domain members to the adapter;
this scaffold does not decide that they clear or preserve stored values.
Final requiredness/nullability must be reconciled with the approved policy
before real persistence is enabled. Withheld banking preservation, immutable
identities/type and retained alias identity/sequence remain firm requirements.

Cross-writer aggregate-token expansion was excluded by the caller. The endpoint
checks and advances creditor_accounts.version_number; it does not claim to
detect independent related-state changes that bypass that version.

## Personal-data logging and rollout

One identifiers-only Alteration event is published inside the Java transaction.
`ApplicantAccountAlterationLoggingListener` sends one asynchronous call after
commit for nonempty changed-person sets. It sends no Consultation call, no call
after rollback and no call for empty sets. Logging false/exception outcomes do
not change the committed result; application diagnostics contain operation and
correlation metadata, excluding raw exception payloads and personal values.

The proposed live identifier strings match the existing Applicant GET listener:
`RM_PARTY` and `RM_THIRD_PARTY_CONTACT`, with actor `OPAL_USER_ID`. Their support
in the Logging Service DB enum remains a deployment dependency. Do not enable
a real database adapter before Logging Service compatibility and the live
identifier mapping have been verified. An Applicant bank holder uses the
Applicant's personal subject identity; do not invent a separate holder ID or
classify an organisation as an individual.

No default port, environment variable, dependency or Helm setting changes.
The release flag remains `release-1c-rm-account-details`, false when unavailable.
Real DB/audit, approved policy and compatible Logging Service delivery precede
production enablement. Existing GET routes and health/Prometheus paths remain.

## Verification

Run focused checks with Docker available for the Spring integration context:

```sh
LAUNCH_DARKLY_OFFLINE_MODE=true ./gradlew test --tests '*ApplicantAccountUpdate*' --tests '*ApplicantAccountAlteration*' integration --tests '*ApplicantAccountUpdateIntegrationTest' checkstyleMain checkstyleTest checkstyleIntegrationTest --no-daemon
```

Then run `./gradlew processResources openApiGenerate compileJava build --no-daemon`.
Inspect the bundled and packaged schemas and generated model names. The
controller integration tests carry story PO-11779 and epic PO-6507 metadata.
Physical audit, timestamp and row-rollback verification requires a delivered
real adapter and its PostgreSQL tests. Functional/smoke tests need a running
service with the appropriate adapters; unavailable defaults cannot demonstrate
a production successful save.
