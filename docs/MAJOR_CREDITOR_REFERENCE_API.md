# Major Creditor reference data — Service LLD draft

PO-12595 extends the existing authenticated `GET /major-creditors` operation
with the live account identifier needed for direct Account Details navigation.
This is a local Maintenance Service LLD draft. External publication and approval
have not been verified.

## Contract and ownership

The operation requires `business_unit_id` and accepts optional `central_authority`
and `active` Boolean filters. Omission means no filter for that property; `false`
remains distinct from omission. The response retains `count`, `refData`, ordering,
and all existing reference properties. Each item now also includes the required,
nullable bigint `creditor_account_id`.

For each selected reference, the repository reads accounts where
`creditor_accounts.major_creditor_id` equals the reference ID,
`creditor_account_type = 'MJ'`, and the account and reference share the requested
Business Unit. One match supplies the ID; no match supplies JSON null. Accounts
of other types or in other Business Units do not provide the link. The reference
is preserved even when no eligible account exists. `active` continues to describe
reference availability, not case status or open order terms.

Multiple eligible accounts for any returned reference cause the whole request to
fail. The service throws `IllegalStateException`; existing exception advice emits
safe 500 Problem Details without returning an arbitrary account or partial list.
Account Details independently enforces destination account access.

## Flow and caching

`MajorCreditorApiController` delegates to `MajorCreditorService`, which retrieves
reference data through `MajorCreditorReferenceDataService`. The latter retains
`majorCreditorReferenceDataCache` and the existing Business Unit / nullable Boolean
filter keys. The existing reference lookup, country fetch and mapper are retained.

The outer service resolves live account links with one parameterized bulk query
for the selected references on every request. An empty reference result skips that
query. The outer service owns a read-only transaction. No per-reference account
queries or database writes are introduced. Existing foreign-key indexes support
this association; query-plan or latency measurements have not been performed.

The mapper creates fresh response items when attaching account IDs. It does not
mutate the cached reference items. Account publication or deletion is consequently
visible on the next request without cache eviction. Reference-data changes retain
the existing cache lifecycle. Enrichment always supplies the current ID or explicit
null before an item is returned.

## Scope and dependencies

No migration, stored procedure, seed data, dependency, permission or configuration
change is introduced. DEBT.1 owns canonical account creation and duplicate
reconciliation; DEBT.2 owns publication reuse. This GET does not reconcile data
or create accounts. Search's configured Business Unit is caller supplied; the
service does not hard-code Business Unit 44. Existing Create Case File and
Authority chooser consumers retain their filters and reference identity.

## Acceptance and verification map

| Requirement | Implementation / coverage |
| --- | --- |
| AC1 unique ID and explicit null | Bulk account projection, enrichment mapper, service and database HTTP tests |
| AC2 filters and wrapper compatibility | Existing controller/database filter matrix, full-item serialization and cache-key tests retained |
| Duplicate safeguard | Service duplicate-link test and safe HTTP 500 database test after cache warmup |
| Cross-unit / other account type isolation | Database HTTP test with same-reference accounts of another unit/type |
| Cache after publication | Database HTTP test warms the cache, inserts and removes a link, and checks each fresh response |
| AC3 common API criteria | Existing authentication/error path retained; Common source access remains GAP-002 |
| AC4 tech decisions | Existing MapStruct mapping retained; TD.11/47/48 source reconciliation remains GAP-002 |
| AC5 service LLD | This local draft; no external publication claim |
| AC6 unit and integration tests | Commands and actual results must be recorded in the delivery evidence |

## Delivery limitations

Full ticket completion requires the missing Common evidence to be supplied and
reconciled (GAP-002). Canonical account data and publication reuse remain upstream
dependencies. A local LLD draft does not prove that the external Maintenance
Service LLD was updated. Live functional/smoke verification needs a configured
running service and authenticated test environment.
