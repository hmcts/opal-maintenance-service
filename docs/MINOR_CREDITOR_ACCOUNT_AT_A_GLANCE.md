# Minor Creditor Account At a Glance

PO-11789 adds `GET /minor-creditor-accounts/{creditorAccountId}/at-a-glance`.
The path identifier is a positive int64. The operation requires authentication,
Search and View Accounts in the creditor account's stored owning Business Unit,
and `release-1c-rm-account-details`. The flag is evaluated once with false as its
fallback. False or unavailable returns 404 Feature Disabled before account reads.

The response contains creditor identity/version, individual or organisation name,
international address/country, optional linked Respondent and payout status.
Account/Party/country identifiers and version are decimal strings. ETag contains
the quoted stored creditor version. Only stored TRUE selects `BACS payments`;
FALSE or NULL selects `Cheque payments`. Payment hold is always false for this
operation; the existing Header Summary continues to return its stored hold.

## Response and source decisions

The physical contract is `src/main/resources/openapi/MinorCreditorAccount.yaml`,
component `AtAGlanceResponse`. Its generated Java name is
`MinorCreditorAccountAtAGlanceResponse`. Public mapper methods convert the database
projection directly to generated response DTOs; packaged-schema validation checks
the final representation. Generated Boolean accessors use `isXxx()` without
changing JSON property names. Required Boolean validation remains on fields.

The following decisions were explicitly agreed during PO-11789 refinement:

- Zero linked Respondents returns 200 and omits respondent_account_id,
  respondent_account_number and respondent_individual_details together.
- One Respondent returns those fields, including the required Boolean
  respondent_individual_details.restrict_personal_information. Both true and
  false are returned. The flag is informational and does not redact the summary.
- Restriction reasons are excluded throughout; Minor Creditor restriction fields,
  banking, contact details, DOB/NINO and aliases are excluded.
- Repeated order terms for the same Respondent collapse into one summary.
  Multiple distinct summaries return a safe 500 after owning-BU authorisation.
  No arbitrary Respondent is selected and no new creation-rule validator is added.
- An Applicant association does not disqualify an MN account or add an Applicant
  Consultation when no Applicant personal data is returned.

These decisions resolve current source differences: the draft logical API's
mandatory linked Respondent versus the DB view's preserved zero-link rows; broad
restriction exclusions in ticket/TDIA versus the subsequently approved Respondent
flag; and any-BU wording versus agreed owning-BU permission. Context documents and
DB tickets are not amended by this implementation.

## Data access and failure handling

A single bound SELECT DISTINCT reads public.v_minor_creditor_accounts_summary,
limited to two rows to identify ambiguity. It reads only response inputs, owning
BU and the source Respondent Party ID needed for Consultation attribution. The
read-only service returns 404 for missing/non-MN accounts, authorises the stored
owner, checks single-result cardinality, maps, validates and publishes the internal
Consultation event. Missing required present data fails response preparation.

Existing safe Problem JSON handling supplies 400 for invalid path values,
401/403 for authentication/permission failures, 404 for absence/disabled feature,
406 for unsupported Accept, 408 for database timeout, 500 for invalid/ambiguous
stored results, and 503 for database unavailability. No manual negotiation guard
or global exception-handler change is introduced. Conditional GET/HEAD follow
existing MVC behavior with the stored version; no new caching policy is added.

## Consultation

| Returned data | Business identifier | Individual identifier | Calls |
| --- | --- | --- | --- |
| Individual creditor | View Account Details - Minor Creditor | Creditor Party ID, RM_PARTY_ID | 1 |
| Organisation creditor | None for the organisation | None | 0 |
| Linked Respondent | View Account Details - Respondent | Respondent Party ID, RM_PARTY_ID | 1 |
| Absent Respondent | None for Respondent | None | 0 |

Use CONSULTATION, authenticated actor OPAL_USER_ID, server UTC time, request IP
and operation/correlation metadata. Deduplicate IDs within a category without
merging different categories. The existing listener sends asynchronous calls
only after commit and successful HTTP200 completion. Denied/invalid/failed,
rolled-back, HEAD and304 operations produce no successful Consultation. Transport
false/exception preserves the prepared response and logs only safe metadata.
No names, addresses, bank values, flags/reasons or raw payload/error values are
included in processing events or application diagnostics.

## Provider dependency and provisional verification

PO-11816 owns the production summary view, migration, owning pgTAP and Database
LLD. The Java consumer currently assumes the clearly marked column contract in
MinorCreditorAccountAtAGlanceRepository; those aliases/types require reconciliation
with the delivered provider before production enablement.

The provisional-minor-creditor-summary.sql integration resource creates a test-only
view over real migrated creditor_accounts, parties, countries, order_terms,
respondent_accounts and Respondent associations. LEFT JOINs preserve unlinked
creditors. It is not Flyway, is never deployed by this story, and must not replace
a delivered view. Its separately registered fictional graph is reset transactionally
without cascades or broad-ID deletion. Unexpected ownership/references fail reset,
including unowned polymorphic Respondent-to-Party and Applicant-to-creditor links.

DB-04 decision: **No migration-specific boundary assertions required** for this
backend story: it adds no production migration or provider object. The provisional
overlay's consumer behavior is covered by
MinorCreditorAccountAtAGlanceRepositoryIntegrationTest and
MinorCreditorAccountAtAGlanceGetIntegrationTest on PostgreSQL17. This decision is
subject to final review and does not waive PO-11816's provider pgTAP/upgrade checks.
Run the maintained dbUnitTest under build and record its separate evidence.

After PO-11816 delivery, run the same consumer scenarios without installing the
provisional view, record the authoritative provider revision and resolve alias/type
mismatches. Provisional success alone is not delivered-provider acceptance.

## Deployment and delivery

No dependency, new configuration/secret, Helm setting or migration is introduced.
Deploy the compatible DB provider before enabling the existing feature flag.
Application rollback uses the normal previous application deployment and leaves
independently owned compatible database objects intact. Operational endpoints
remain unchanged. Record observed tests/limitations in the handoff; do not treat
local LLD drafts as published Maintenance Service LLD updates.
