# Update Respondent Account Case Information

Maintenance Service LLD supplement for PO-11801. Describes the root PATCH and
its provisional database consumer contract. Actual DB-team delivery and canonical
Maintenance Service LLD incorporation/readback remain separate acceptance steps.

## References

- [PO-11801: BE - Update Respondent Account](https://hmcts.atlassian.net/browse/PO-11801).
- [Account Details TDIA](https://hmcts.atlassian.net/wiki/spaces/PO/pages/271486078/TDIA+RM+-+Account+Details+ACD).
- [Physical API contract](../src/main/resources/openapi/RespondentAccount.yaml).

## Contract

`PATCH /respondent-accounts/{respondentAccountId}` requires authentication,
Account Maintenance permission 7 in the account's **stored** owning Business Unit,
and `release-1c-rm-account-details` explicitly true. False/unavailable returns 404
Feature Disabled before account access for an otherwise valid request. A caller
BU header cannot establish ownership or grant permission.

Submit exactly one complete editor group; omitted groups remain unchanged:

| Group | Writable values | Removal |
| --- | --- | --- |
| `case_type` | `REMO In`, `REMO Out`, `REMO Out (CMS)` | Cannot clear or submit `Unknown`. Migrated SQL NULL remains until a known choice is saved. |
| `account_comment` | String up to 1,000 characters | `""` removes; null is invalid. Removal returns `""`. |
| `authority` | All three members: `central_authority_id`, `remo_reference`, `ca_reference` | Each member is required and nullable. Null removes that selection/reference; empty reference strings are 400. |

Authority ID is a positive decimal BIGINT string or null. REMO reference is 1–20
characters or null; CA reference 1–50 or null. Populated strings retain spelling
and spacing; no trimming or reference-format regexp. Carry unchanged references
forward when removing only the selection. Choose an existing active Major
Creditor with central_authority=true in the stored BU. Authority name is
response-only; do not mutate or delete the Major Creditor master.

Unknown/missing properties within the selected group, zero/multiple/null groups,
read-only metadata and invalid values return400 Problem JSON. Original bytes
are validated before generated-model binding through `@OpenApiRequest`, including
required-nullable presence. Source ownership is `openapi/RespondentAccount.yaml`;
bundled/generated names are RespondentAccountUpdateRequest/Response/Authority.
No separate validation-schema export or manual Accept parser is maintained.

The three writable text limits count Unicode code points in both the raw schema
and generated Bean Validation (`x-code-point-length` / `@CodePointLength`),
including supplementary characters. Remaining PATCH binding failures return
safe400 Problem JSON without logging rejected values. This fallback is scoped
to the PATCH request model and preserves other endpoints' handling. Recognised
connection/resource failures wrapped by transaction startup return safe503;
unknown transaction-start failures remain500, with no original diagnostic cause.

Success 200 contains `respondent_account_id`, `version_number` and only the
selected group, including on no-op saves. IDs/version are decimal strings to
preserve PostgreSQL BIGINT precision in browser clients. Internally IDs/version
use Long and owning BU uses Short. Authority reuses the sparse read summary:
selected ID/name appear together; absent members omitted; entirely cleared `{}`.

```json
{
  "authority": {
    "central_authority_id": null,
    "remo_reference": "FR/2026/00482",
    "ca_reference": "CA/2026/01842"
  }
}
```

This removes only the association. A changed save from version 7 returns ETag
`"8"` and the saved group:

```json
{
  "respondent_account_id": "932001",
  "version_number": "8",
  "authority": {
    "remo_reference": "FR/2026/00482",
    "ca_reference": "CA/2026/01842"
  }
}
```

## Persistence, version and transaction

One governing respondent_accounts.version_number protects this PATCH and full
Respondent Party PUT. If-Match requires one quoted non-negative BIGINT; missing,
malformed, weak, wildcard, multi-token or overflow is 400. Stale is 409, including
unchanged requests. ETag quotes the same version returned in the body. No cache,
fingerprint,412/428 behavior or automatic mutation retry is introduced.

RespondentAccountEntity is the single account mapping shared by PUT, PATCH and
the read repositories. Its writable fields are casefile_type, account_comment,
remo_reference and ca_reference; DynamicUpdate writes only dirty business columns.
Ownership, child links and version are read-only to JPA. The repository owns
native link writes and the explicit version increment after audit finalisation;
there is no automatic @Version advancement during the earlier business flush.
Both version entry points use the same conditional SQL and refresh the managed
account afterwards, keeping its version and links current across repositories.
PUT retains its managed-lock guard and PostgreSQL lock until transaction end;
the account stays managed instead of being evicted.

RespondentAccountAssociationEntity owns the selected Central Authority relationship
in respondent_account_parties. Existing choices preserve association ID; removal
deletes only that relationship; a new choice uses the existing sequence. There
are no Party, Creditor Account, alias, employer, Third Party or master updates,
and their last-changed timestamps remain unchanged.

The service first validates that exactly one editor group is supplied, determines
the UpdateType, then uses an explicit switch to delegate the complete operation.
Each concrete updater owns its full flow and @Transactional boundary:

| Component | Responsibility |
| --- | --- |
| `RespondentAccountCaseTypeUpdater` | Complete case-type operation, including permission/version checks, audit, save and response. |
| `RespondentAccountCommentUpdater` | Complete comment operation, preserving empty-string removal and null/empty no-op equivalence. |
| `RespondentAccountAuthorityUpdater` | Complete Authority operation, validating the selection once and preserving association-before-root write order. |

There is no generic updater contract, prepared-value carrier or shared save
executor. The repeated checks and save steps are intentional at this stage.
Each updater keeps request values local, reads only its editor's query and maps
its own response. The response mapper retains database-to-JSON conversions.

Each updater's transaction keeps these steps together:

1. Reads its selected editor's joined snapshot without an explicit write lock. Uses its stored BU
   for authorisation and checks If-Match against that same snapshot's version
   before accepting no-op. Authorisation precedes relationship-error disclosure;
   every joined row has the same root ownership and version.
2. Validates the selected choice and compares effective values. NULL/legacy empty
   optional text are equivalent. No-op200 preserves version/history/timestamps
   and calls neither audit nor external logging.
3. For real changes, validates version capacity/BU audit actor, loads the managed
   writable entity and calls p_audit_initialise for this respondent account.
   There is no separate version-only lookup or second read-time If-Match check.
4. Applies/flushes JPA changes. Authority association changes flush **before**
   making root references dirty, giving Authority writers consistent DML order.
5. Calls p_audit_finalise with stored BU, authenticated BU-specific actor and
   ACCOUNT_DETAILS. Procedures own changed-item comparison/catalogue/history.
6. Conditionally updates version WHERE account ID/version still match. Zero
   affected rows means 409 and complete rollback, including inserted relationships
   and business amendments. Refreshes the shared managed account after the native
   update. PostgreSQL still takes ordinary DML locks.
7. Rereads/maps/schema-validates saved selected output, raises an immutable
   internal Alteration event and commits. External publication follows commit.

The initial snapshot supplies joined comparison/response values; the managed
entity supplies JPA dirty tracking only when a change is needed. Unchanged saves
use one account SELECT, without loading a writable entity. The final conditional
version update protects changed saves from concurrent writers; repeated Java
version comparisons would not close that race under READ COMMITTED isolation.
The saved-response version check compares against the incremented version,
rather than rechecking the client's If-Match.

Both initial and saved reads use the query for the selected editor:

| Repository query | Editor values | Relationships joined |
| --- | --- | --- |
| `findCaseType` | Case type | Respondent association |
| `findAccountComment` | Account comment | Respondent association |
| `findAuthority` | REMO/CA references, Authority association ID and selected ID/name | Respondent association, Authority association/Major Creditor |

Each query also selects the account ID, stored BU, version and Respondent
Party ID directly from the Respondent association for Alteration logging.
Each query populates the common context and its selected editor's business
values in the existing projection. Comment/case-type reads do not join or select Authority data.
Authority selection eligibility is still checked separately against the chosen
Major Creditor. No new query runs for an unselected editor.

The stored Respondent association is trusted to identify an individual Respondent.
PATCH does not join Parties or repeat account-type/organisation checks. Missing
Respondent associations and ambiguous relationships are still rejected.

All writes/audit/version share the configured transaction manager/connection.
No procedure commits independently. Overflow fails safely for changed saves;
an unchanged maximum version remains readable. A response-validation or deferred
commit failure rolls back the entire save and produces no external event.

A concurrent association insert can make the provisional audit view ambiguous
before a loser's final version CAS. The updater's transaction proxy rolls that
failed save back before its audit exception reaches the non-transactional
coordinator. Only that failure path reads the governing version in a configured
read-only repository transaction, without reloading personal account details.
A different valid version produces 409; an unchanged, missing or invalid version
preserves the audit failure. If the classification read cannot complete, the
original audit failure is preserved. Successful saves and other error types do
not perform this lookup. The failed save is never continued or retried. Ordinary
PUT audit failures keep their existing status. The audit marker extends
RuntimeException so Spring's JPA exception translator does not convert it into
InvalidDataAccessApiUsageException before the coordinator can recognise it.
Maintenance advice explicitly retains the marker's generic 500 response when
no version conflict is established.

## Errors and sensitive data

Common Problem JSON:400 validation/parameter/header,401 authentication,403
stored-BU permission,404 missing root/Respondent or disabled feature,406 response
media,408 recognized timeout,409 stale/conflicting write,413 raw-body bound,
415 request media,500 stored/audit/persistence invariant,503 unavailable DB.
Errors have no success ETag. Duplicate Respondent relationships return500 for
every editor; Authority reads also reject
duplicate Authority relationships. Never choose an arbitrary relationship row.

An Authority edit requires any existing selection to resolve to its Major
Creditor/name before auditing, so amendment history has a valid before-image.
A broken Authority link therefore blocks Authority removal, replacement and
reference changes. Comment and case-type edits, including no-op requests, do not
require that unrelated link to resolve; they leave its association unchanged.

An unchanged comment/case-type request also ignores duplicate Authority
relationships because it reads no Authority data and performs no audit/write.
A real amendment still invokes the shared audit procedure, whose whole-account
snapshot rejects duplicate Authority rows. That failure remains500 and rolls
back the entire save; splitting the application queries does not change the
database audit contract or make real saves independent of that audit view.

The controller calls the case-information routing service, which delegates to
the selected updater's @Transactional update method.
Spring performs rollback for unchecked failures; no manual rollback is used.
Exceptions propagate to existing Maintenance/common-lib advice. A targeted
Maintenance handler maps recognised transaction-start connection failures to503
and other startup failures to500. There is no endpoint-specific persistence
response handler; the coordinator sanitises the failure categories below before
they reach the shared advice.

PATCH persistence/transaction failures can contain personal field values in
PostgreSQL DETAIL, including failures raised during deferred commit. After the
updater transaction has rolled back, the coordinator replaces GenericJDBCException,
JpaSystemException and TransactionSystemException diagnostics with fixed operation text, the
framework exception category and a validated five-character SQLSTATE. The
original database message, SQL, row details and cause chain are not retained.
The same persistence category and SQLSTATE reach the existing common advice, retaining
its HTTP status, Problem JSON type and retry metadata. These failures are not
retried and do not perform the separate audit-failure version lookup.

Shared advice and other endpoints are unchanged. The shared409 classification
for a general data-integrity failure remains accepted. Existing Hibernate and
publisher diagnostic suppression and PATCH binding safeguards remain in place.
The contract excludes request/response bodies, comments, references, amendment
values, personal/banking data and credentials from logs, while retaining
operation/error correlation and safe diagnostic metadata.

## Alteration mapping

| Field | Mapping |
| --- | --- |
| Category | ALTERATION |
| Operation | Amend Case Information - Respondent |
| Individual | Sole stored Respondent Party ID, RM_PARTY_ID, once |
| Actor | Authenticated global user ID, OPAL_USER_ID |
| Time | Server UTC processing Instant |
| IP/correlation | Established trusted request IP and captured Opal operation ID |

One real changed save produces one integration call, including when all three
Authority business items change. Their three amendments are separate from the
single processing event. Linked Authority/Applicant/Employer/Third Party IDs are
excluded because their records are not changed. Comment text is not parsed for
participant identities. No-op/invalid/denied/stale/rollback makes zero calls.

The shared RespondentAccountAlterationLogger/Event/LoggingListener supports the
two actual mutation operations with explicit producer selection and a closed
operation enum. Existing PUT labels, role identifiers and call counts remain.
Consultation logging is unaffected. The listener runs AFTER_COMMIT only.
Publisher false/exception retains 200/ETag and saved data/history/version, logs
fixed operation/correlation without raw error/payload, and never replays the
mutation or waits for the Logging Service consumer to persist it.

## Delivery and verification

DB-team prerequisites: PO-11804 nullable live case type; PO-11793/PO-11782/
PO-11819 catalogue/history; PO-11811/PO-11799/PO-11798 audit view/procedures.
The guarded PO-11786-respondent-audit version 2 fixture enables local development
only. Reconcile actual delivered revisions/signatures/catalogue, remove test-only
adjustments and rerun native plus backend save/failure/concurrency consumers
without provisional objects. No production migration/dependency/config change
is included. Disable the existing release flag to roll back endpoint exposure;
committed history/business changes are not automatically undone.

Contract/unit and PostgreSQL integration tests cover groups, no-op, eligibility,
audit/flush/version order, rollback/privacy through deferred commit, real lock
waits and PUT/PATCH interoperability. Owning pgTAP suites cover audit business
items, full text, name history and optional removals. Exact execution evidence
belongs in the private PO-11801 verification record. The reusable collection is
am/postman; the simple ticket guide/data/evidence is am/tickets/PO-11801.
Canonical service LLD incorporation/readback, actual-provider execution and
external FE agreement are not established by this local supplement.
