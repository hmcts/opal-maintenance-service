# Account notes — POST /notes

PO-11796 adds immutable standard notes to published Respondent, Applicant and Minor Creditor accounts. The operation is implemented in Maintenance Service and guarded by `release-1c-rm-account-details`, with false as the unavailable-value fallback.

The source contract is [Note.yaml](../src/main/resources/openapi/Note.yaml). The logical API and current BE ticket require a generated Note ID; the FE ticket also expects the saved association, type, text and author/time. The response below includes those fields. It does not introduce a notes-read endpoint.

## Request and response

Required headers:

```http
Content-Type: application/json
Business-Unit-Id: 77
If-Match: "7"
```

```json
{
  "note": {
    "record_type": "respondent account",
    "record_id": "1001",
    "note_type": "NT",
    "note_text": "Spoke with the respondent about the next payment."
  }
}
```

All four Note fields and the envelope are required and non-null. Unknown properties, including attempted replacements for server-generated fields, return 400. Account IDs are positive decimal strings within the signed PostgreSQL BIGINT range. The exact logical account types are `respondent account`, `applicant account` and `minor creditor account`.

New notes must have type `NT` and contain 1–1,000 Unicode code points. Whitespace-only text, leading/trailing spaces, tabs and line breaks are preserved exactly. Empty text, over-limit text and NUL are rejected. The original-byte OpenAPI validator and generated code-point constraints enforce the same note-text length rule. Existing legacy `MN` notes are unchanged.

A successful request returns 201 with the saved representation:

```json
{
  "note_id": "9001",
  "record_type": "respondent account",
  "record_id": "1001",
  "note_type": "NT",
  "note_text": "Spoke with the respondent about the next payment.",
  "posted_by": "BUU-1",
  "posted_by_name": "David Morgan",
  "posted_date": "2026-12-15T10:30:00.123456Z"
}
```

These are fictional example values. Note/account IDs remain strings to preserve BIGINT precision in browser clients. `posted_by` is the authenticated Business Unit User ID, which is an opaque string, and `posted_by_name` is that user's authenticated display name. Neither is accepted from the request. Recording time comes from the server UTC clock at PostgreSQL microsecond precision.

No account ETag is returned for the new Note resource and no read-note Location is invented. After confirmed success, the FE refreshes the receiving account's Header to obtain its updated version and returns to that account's At a glance page.

## Account and permission resolution

| Logical type | Receiving account/eligibility | notes.associated_record_type | notes.associated_record_id | Governing version |
| --- | --- | --- | --- | --- |
| respondent account | Existing Respondent Account | respondent_accounts | Respondent account ID | respondent_accounts.version_number |
| applicant account | Existing creditor account with an Applicant association | creditor_accounts | Creditor account ID | creditor_accounts.version_number |
| minor creditor account | Existing MN creditor account | creditor_accounts | Creditor account ID | creditor_accounts.version_number |

An Applicant association identifies a creditor account, rather than a Party. Applicant and Minor Creditor roles may refer to the same creditor root; they share its version. An EXISTS predicate checks the Applicant role without multiplying the account result when associations repeat. Adding a note does not need Party, address, bank, contact or amendment data, and it does not restrict the account subject to an individual.

The supplied Business Unit must match the account's stored owner. The authenticated Maintenance-domain Business Unit User must hold **RM Add Account Notes**, catalogue identifier **32**, in that stored BU. The standalone notes permission is sufficient for this API; the account's reading permissions remain separate. An Account Maintenance, enquiry, bank-view or Fines notes grant does not substitute for it.

Permission 32 is evidenced by User Service catalogue source revision `3797cf4853fc294dd02f79a89781067f4fc59f29`, with provider migrations V1_88/V1_89. Provider deployment and BU role assignment must be completed before enabling the operation for a user. This change adds the notes descriptor without changing the descriptors of other Maintenance APIs.

The older FE/function text says Account Maintenance and the FE draft leaves note versioning open. The current BE ticket, promoted TDIA and logical API specify the dedicated notes permission and mandatory version check; this endpoint follows those explicit rules. The FE response expectation is retained in the full response above.

## Save transaction

[AccountNoteService](../src/main/java/uk/gov/hmcts/opal/service/AccountNoteService.java) owns one Java-managed transaction:

1. Resolve the receiving account's ID, stored BU and version. Authorise creation there and reject a stale If-Match.
2. Insert the exact text into `public.notes`, using `public.note_id_seq` and authenticated posting metadata.
3. Conditionally advance the receiving root's version once. A concurrent update causes an optimistic conflict and rolls back the note insert.
4. Map and validate the saved representation and register immutable processing metadata. Publish Collection after commit.

The initial check gives a stale editor a conflict before insert. The conditional UPDATE independently protects the transaction against a writer committing after that check. There is no second If-Match parse, manual pessimistic lock or forced extra version increment. Existing repository version operations retain their managed-root refresh; the service does not reload the account to construct its Note response.

The insert and root version update commit or roll back together. Invalid stored versions, version overflow or unusable server author metadata fail without partial writes. Sequence gaps after rollback are normal. No account field-amendment record is created, and neither audit initialise nor audit finalise is called.

## Processing log

One committed creation produces one asynchronous Collection submission through the existing LoggingService integration:

| Field | Value |
| --- | --- |
| businessIdentifier | Add Account Note |
| category | COLLECTION |
| createdBy | Authenticated global user ID, OPAL_USER_ID |
| individuals | Receiving account ID, RM_RESPONDENT_ACCOUNT_ID or RM_CREDITOR_ACCOUNT_ID |
| createdAt | Captured server UTC operation time |
| ipAddress | Existing normalised originating IP metadata |

The account identifier identifies the record containing the collected personal data; the authenticated author is the actor. People are not extracted from free text. There is no invented mentioned-person identifier or duplicate author/category event. Applicant and Minor Creditor use the same physical creditor identifier type, and one POST never logs both roles separately.

[AccountNoteCreatedEvent](../src/main/java/uk/gov/hmcts/opal/event/AccountNoteCreatedEvent.java) contains metadata only. [The listener](../src/main/java/uk/gov/hmcts/opal/logging/AccountNoteCollectionLoggingListener.java) runs AFTER_COMMIT with fallback execution disabled. Denied, invalid, disabled, stale, failed and rolled-back requests produce no successful Collection submission. Both false and throwing publisher failures are contained after commit and reported using fixed operation/result and correlation metadata; the note remains saved and its successful response is preserved.

Note text, author names, banking, contacts, tokens and raw SQL diagnostics are excluded from application and processing logs. The producer-defined root identifier types are documented here; they are not presented as a provider's pre-existing enum values.

The inspected Logging Service database catalogue does **not** yet contain `RM_RESPONDENT_ACCOUNT_ID` and `RM_CREDITOR_ACCOUNT_ID`. Provider delivery of both values is a deployment prerequisite for persisted Collection records. Private local verification adds them only to the retained local Logging database; that adaptation does not establish production provider readiness. The release flag must remain disabled until the target Logging provider supports this mapping, alongside the User permission deployment and assignment described above.

## Errors and uncertain outcomes

| HTTP status | Meaning |
| --- | --- |
| 400 | Invalid body, type, identifier, text or required header |
| 401 | Missing/invalid authentication |
| 403 | Missing stored-BU notes permission or BU header mismatch |
| 404 | Missing requested account/role, or Feature Disabled |
| 406 / 415 | Unsupported response/request media type, through MVC negotiation |
| 408 / 503 | Database timeout/unavailability |
| 409 | Stale version, competing writer or existing integrity-conflict category |
| 413 | Configured operational request-body byte limit exceeded |
| 500 | Unexpected server/persistence failure |

Error bodies use correlated Problem JSON. [NotesExceptionHandler](../src/main/java/uk/gov/hmcts/opal/controllers/advice/NotesExceptionHandler.java) sanitises the unsafe persistence families for this controller while preserving genuine timeout, outage and conflict categories. It does not pass native exception payloads to the shared logging factory and does not change other APIs' handlers. Normal safe shared handlers remain in use. There is no manual Accept preflight.

Creation is not idempotent. Two deliberate submissions with current successive versions create two notes. Neither a timeout nor a processing-log failure triggers a server replay. If a response is lost after commit, the FE cannot conclude that the note was not saved: retain the user's text, avoid automatic resubmission and investigate the uncertain outcome before a deliberate retry. No note-read recovery endpoint or durable idempotency/outbox mechanism is introduced.

## Delivery and verification

The existing notes table/sequence/enums and account version columns are sufficient; this feature adds no Flyway migration, temporary database provider, dependency, environment variable or Helm change. The release flag defaults to false, including when no value is available, and is evaluated once per otherwise valid request before account business processing.

Automated verification uses official migrated PostgreSQL tables, the actual transaction/listener boundary, independent-session same-version races, a shared-creditor alternate-role race and the existing root-writer contract. Native PostgreSQL failures and after-commit transport failures are tested for safe diagnostics and non-replay. Contract tests cover raw/generated-model Unicode and whitespace handling, server-owned properties, required response metadata and string identifiers beyond browser safe-integer precision.

The shared API-wide local Postman collection contains the Notes operation. Ticket-specific setup, expected responses and execution evidence remain private under `am/tickets/PO-11796`. Developer-owned databases and accumulated notes/history are retained across manual runs. A local repository LLD document is not a claim of external Confluence publication; any required external publication, operational deployment and human/QA approval remain separately verified delivery steps.
