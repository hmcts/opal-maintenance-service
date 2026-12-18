# Minor Creditor Account details

Local Maintenance Service LLD supplement for PO-11791. External publication and
persisted-content readback of the canonical Service LLD remain outstanding.

`GET /minor-creditor-accounts/{creditorAccountId}` returns an MN creditor's
identity, stored version, Party names, international address/country and banking
representation. Positive int64 path IDs become decimal strings in JSON, as do
Party/country IDs and the version. ETag is the quoted stored creditor version.
The physical schema is `MinorCreditorAccount.yaml`, `DetailsResponse`; the
Java response is `MinorCreditorAccountDetailsResponse`.

## Access and response preparation

The existing `release-1c-rm-account-details` flag is evaluated once, default false.
False or missing gives 404 Feature Disabled before the repository is called.
Authentication and Search and View Accounts in the stored owning Maintenance
Business Unit are required. The selected policy follows the earlier Account
Details endpoints rather than the logical specification's any-BU wording.

One bound SELECT reads `creditor_accounts` by primary key with type MN, left
joining its `minor_creditor_party_id` to `parties` and Party `country_id` to
`countries`. No new migration, view, stored routine, lock or association join is
needed. Missing/non-MN accounts give 404. Owning-BU authorisation precedes response
preparation. Missing required stored response data produces a safe 500 rather
than a partial success. The read-only transaction makes no version/data changes.
An Applicant association neither excludes the account nor adds Applicant data or
Consultation events.

The mapper's public method converts the projection and prepared banking to the
JSON DTO. Banking selection is outside the mapper; packaged response-schema
validation enforces final required output. Only the applicable individual or
organisation name branch is returned. NULL organisation follows existing FALSE
mapping. DOB, age, NINO, restrictions/reasons, aliases, contact, employment and
foreign-authority-reference fields are excluded.

## Bank-view permission delivery and configuration

Banking requires the independent RM_VIEW_CREDITOR_BANK_DETAILS numeric permission
in the same owning Maintenance BU. Account reading is still required. The current
upstream User Service catalogue has no confirmed ID for this RM permission.

`opal.account-details.bank-view-permission-id` can be supplied through
`OPAL_RM_BANK_VIEW_PERMISSION_ID`. It is deliberately unset by default in local
and Helm deployments: the caller receives 200 with the bank type and neither
nested bank object. Positive configured IDs use the shared numeric grant model;
nonpositive/malformed settings reject startup. There is no display-name matching
and no default to the Fines VIEW_CREDITOR_BACS permission (11).

The User Service permission/catalogue and role-data owners must confirm/deliver
the ID and grants (PO-11805 / PO-11774), then configure this binding and verify
real authorised and unauthorised users in the owning BU before enabling banking.
Synthetic test bindings and explicitly labelled local surrogate grants prove the
consumer mechanics only. They do not establish provider delivery. To roll back
bank visibility, remove the binding and restart; the GET continues with withheld
banking. No additional secret, dependency or deployment migration is introduced.
The normal Helm environment map may carry the confirmed value when available;
no deployment overlay currently enables it.

## Banking selection

| Stored bank data | Returned bank type | With grant | Without grant |
| --- | --- | --- | --- |
| Populated non-UK JSON | Non-UK Bank | Only non_uk_bank_details | Neither nested object |
| Otherwise any UK column | UK Bank | Only uk_bank_details | Neither nested object |
| No bank data | None or not applicable | Neither nested object | Neither nested object |

Non-UK takes precedence over UK. SQL NULL, JSON null and an empty JSON object do
not populate non-UK banking. Selection ignores `pay_by_bacs`. BIC/SWIFT and IBAN
are optional; other required fields follow canonical CommonObjects bank schemas.
The five optional canonical non-UK properties omit absent values in generated
JSON, matching their string-only-when-present schemas; input rules are unchanged.
Malformed visible banking fails safely. Withheld banking is not converted into
field values, so incomplete legacy details do not prevent an otherwise valid
account response. No raw stored JSON or field values enter diagnostics.

## Consultation

An individual creditor produces one `View Account Details - Minor Creditor`
CONSULTATION with the returned creditor Party ID as RM_PARTY_ID. The actor is
OPAL_USER_ID, time is server UTC, and request IP/correlation follow the existing
listener. Organisation-only results produce zero calls. Applicant
relationships do not add an Applicant or Respondent Consultation.

Bank details are attributed to the creditor account and its linked Party. They
use the same creditor identity for Consultation and do not create an additional
participant. Do not infer a separate individual from the bank account name.

The existing listener waits for commit and successful HTTP completion. Denial,
invalid data, rollback, failed completion, HEAD and 304 generate no successful
Consultation. Asynchronous publication false/exception preserves the GET and
logs safe operation/category metadata, without names, addresses or bank data.

## HTTP and verification

Existing MVC negotiation and Problem JSON handling supply 400/401/403/404/406/
408/500/503. No manual Accept guard or global exception override is added.
Conditional GET and HEAD retain the existing MVC stored-version behaviour;
no new cache policy is introduced.

| AC | Implementation and evidence |
| --- | --- |
| 1 | Unique-key projection, mapper and final schema; real PostgreSQL/HTTP whole-body, international address, Applicant, NULL organisation, precision and no-write checks. |
| 2 | Prepared banking and optional numeric access binding; UK/non-UK/None, precedence, withheld/visible incomplete data and shared-model scope tests. Real RM permission delivery remains outstanding. |
| 3 | Required owning-BU read permission before mapping, independent banking; 401/403 and bank-only/other-BU/domain tests. |
| 4 | Existing feature annotation; once/false-fallback/disabled/missing-before-read HTTP checks. |
| 5 | Existing event/listener with new response selection; metadata, exact counts, commit/rollback/completion/HEAD/304 and transport failures tested. Bank details use creditor Party attribution without an additional participant. |
| 6 | Safe correlated Problem HTTP tests for the documented errors. |
| 7 | Existing generated interface, mapper, schema, flag and event patterns; canonical User permission/grant integration remains pending. |
| 8 | This local supplement; external Service LLD publication/readback is not completed. |
| 9 | Focused unit and PostgreSQL integration tests plus full build, coverage and private manual/Postman evidence. See private ticket verification record for exact results. |

Test-owned SQL inserts fictional rows over existing migrated tables in disposable
PostgreSQL 17. Setup refuses identity collisions and is atomic; cleanup occurs
only after successful creation and refuses unrelated polymorphic references.
The fixture is excluded from the application jar. It changes no database-owned
contract: DB-04 records no new pgTAP assertions because this is a read-only
consumer and test data, with no production schema/routine/migration change.
The maintained pgTAP suite remains part of `build`; its result is recorded
separately from the new repository/HTTP tests. Fresh/upgrade migration testing,
new routine exception ownership and concurrent writer coordination are not new
feature requirements because this change introduces none of those objects.

Private manual setup and expected-response cases live in `am/tickets/PO-11791`;
the exploratory API request remains ticket-independent in `am/postman`.
Local evidence cannot establish shared environment deployment, actual RM grants,
FE consumer readiness, canonical LLD publication, CI, QA or human sign-off.
