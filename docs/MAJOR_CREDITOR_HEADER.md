# Major Creditor Header API

PO-11781 implements `GET /major-creditor-accounts/{creditorAccountId}/header-summary`.
The generated API is implemented by `MajorCreditorAccountApiController`, backed by
`MajorCreditorAccountHeaderService`, a read-only transactional reader, MapStruct
mapper and `MajorCreditorAccountHeaderRepository`. The repository executes a
parameterised native JPA query against PostgreSQL; there is no fallback adapter
that returns fabricated data. No entity is needed for this read-only projection.

## Response and access

The flat response has nine required, non-null fields:

| Field | JSON type / source |
| --- | --- |
| `creditor_account_id` | Positive decimal string; creditor account |
| `account_number` | String; creditor account |
| `account_type` | Exactly `Major creditor` |
| `major_creditor_id` | Positive int64 integer; linked master |
| `major_creditor_name` | String; linked master's `name` |
| `business_unit_id` | Positive int16 integer; account's stored owning unit |
| `version` | Nonnegative int64 integer; account's `version_number` |
| `awaiting_payout` | Signed monetary number, multiples of 0.01; Header view |
| `payment_hold` | Boolean; stored `creditor_accounts.hold_payout` |

The same version is returned as a quoted `ETag`. The user must authenticate and
have Search and View Accounts permission in at least one Maintenance Business
Unit. The permitted unit need not match the account's owning unit. This endpoint
does not return banking fields or require a banking permission.

Only `creditor_account_type = 'MJ'` is selected. A linked Central Authority remains
eligible; there is no `central_authority` or master `active` filter. Missing and
non-MJ accounts share the agreed 404 Problem JSON response without an ETag.
Invalid identifiers return 400, unauthenticated requests 401 and missing
permission 403. Invalid stored representations return the shared safe 500;
database unavailability uses the shared 503 handler. Mapping/schema diagnostics
are discarded so stored values cannot enter the error response.

The query reads identity, governing version and stored hold in the same
read-only repeatable-read transaction as the payout projection. Duplicate view
rows are rejected; the API never chooses an arbitrary row. Stored signed payout
values are returned unchanged, including zero and negative totals.

## Database dependency and deployment

The consumer currently requires `public.v_major_creditor_account_header` to
expose `creditor_account_id bigint` and `awaiting_payout numeric`. Identity, master,
owning unit, version and hold are joined from the existing `creditor_accounts`
and `major_creditors` tables. This is the API's minimal consumer contract; parity
with the separately delivered production view remains to be verified.

PO-11813 owns that view. Under current TDIA rules it must sum this creditor
account's transaction amounts strictly after its latest BACS or CHEQUE marker;
without a marker all dated transactions qualify, and an empty set returns zero.
PO-11794 owns creditor transactions. Their schema, financial calculation and
production population/backfill are outside this API ticket. Neither migration
exists in the current baseline. Deploy those dependencies before exposing this
endpoint; without the view, requests fail through the shared server-error path.
No successful fallback response or payout calculation is implemented in Java.

This change adds no migration, dependency, environment variable, permission
catalogue entry or backend release flag. The TDIA explicitly places the Account
Details release flag in the FE; no extra BE gate has been inferred. Rollback is
the application rollback; no database objects are changed by this API ticket.
External LLD publication and deployment have not been performed.

## Personal-data processing boundary

No new identifier categories or Major Creditor-to-person mappings have been
invented. The supplied TDIA describes Consultation events for identifiable
subjects in the wider journeys but does not establish the applicable Major
Creditor subject identifier mapping. This implementation does not emit a
successful Consultation event. Confirm the applicable mapping and extend the
existing processing integration if required before treating that ticket
criterion as complete. Rejected requests must not emit successful events.

## Verification and acceptance evidence

| Behaviour | Evidence |
| --- | --- |
| Nine fields, JSON types, required/non-null contract, signed cents | `MajorCreditorAccountHeaderSchemaTest`, `MajorCreditorAccountHeaderServiceTest`, HTTP integration response-schema validation |
| Actual controller/service/mapper/JPA wiring | `MajorCreditorAccountHeaderIntegrationTest` with PostgreSQL 17 |
| MJ eligibility including Central Authority; MN/CF/missing 404 | Real database query integration cases |
| Stored hold, zero/negative payout, governing version and ETag | Unit and PostgreSQL HTTP cases |
| Authentication, permission and invalid identifiers before data access | Access unit tests and HTTP integration cases |
| Read-only transaction, duplicate rows, invalid version, database outage | Unit and HTTP integration cases |
| View calculation, payout timestamp boundaries and population | Requires separately delivered DB objects; not established by the API fixture |
| Applicable Consultation integration and externally published LLD | Unverified; see processing and deployment boundaries above |

The PostgreSQL integration fixture supplies only the two-column view consumer
contract and precomputed totals. It verifies the real joins, enum filter, JDBC
mapping and HTTP stack. It does not reproduce or validate the DB-owned payout
calculation. Fixture objects and records are removed after each test.

Run the maintained checks in [Testing](TESTING.md) and
[OpenAPI Guidelines](OPENAPI_GUIDELINES.md). Exact commands and results for this
local delivery are recorded in the local PO-11781 delivery evidence. The ticket
remains **Not Agent Complete** until its production view contract, applicable
processing mapping and any required publication evidence are resolved.
