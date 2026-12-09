# Applicant Account At a Glance development boundary

`GET /applicant-accounts/{applicantAccountId}/at-a-glance` implements the HTTP, admission, transaction, mapping, response validation and post-commit audit flow against replaceable persistence and audit interfaces. The user explicitly authorised mocking the DB layer for this development. This document does not claim production persistence, remote logging acceptance or ticket completion.

## Contract and admission

`ApplicantAccount.yaml` owns AtAGlanceResponse and the dedicated nested summary components. Responses use snake_case with required String respondent_account_id/respondent_account_number, exactly one applicant_account_party and respondent_individual_details, Boolean is_creditor and numeric version. ETag quotes the governing creditor-account version. IDs and relationship/party IDs remain distinct positive decimal Strings. The path follows the existing positive int64 binding; it is the sole request parameter.

The Applicant summary returns individual identity, DOB, completed-years String Age and restriction flag, or organisation name, plus address. Address preserves the existing country_id reference representation. Optional values are absent. Surname is required for Applicant and Respondent individuals; forenames are optional, matching publication, and are omitted when absent. Absent stored organisation/restriction flags map to false. An organisation summary excludes foreign authority reference. Respondent details permit only title, forenames, surname and restriction flag. Contacts, aliases, third-party details, bank details, restriction reason, Respondent DOB/Age and header fields are excluded by schema and mapping.

Payout status is present exactly when is_creditor is true. Payment method is exactly BACS payments for true pay_by_bacs, otherwise Cheque payments; payment_hold is always false. The adapter must establish is_creditor from an order-term existence check matching both the linked Respondent and requested creditor, including active, expired and completed terms. Mapper/HTTP tests supply the eligibility result; they do not prove the eventual query.

`release-1c-rm-account-details` is checked with false fallback before transaction acquisition/data access. Missing view permission denies access. The existing local Search and View Accounts permission 6 in any Maintenance BU is reused; no bank-view permission is needed. Effective RM permission provisioning still needs external confirmation.

The reader opens a read-only REPEATABLE_READ transaction, rejects missing/ambiguous associations, verifies requested-account identity and required individual identities, and validates the complete serialized response against the cached bundled schema before publishing an identifier-only event. Version absence/negative returns existing 409; invalid stored identity/representation returns safe 500; no matching association returns shared 404; data-source or transaction acquisition failure returns shared 503. Invalid paths return 400, authentication/permission failures 401/403, disabled gate standard Feature Disabled 404.

## Mocked persistence boundary

`ApplicantAccountAtAGlanceDataSource.findApplicants(Long)` returns at most two matching association rows. Production adapters must preserve ambiguity instead of selecting an arbitrary relationship. The data record supplies Applicant account/party and relationship identity, linked Respondent account/party, version, eligibility and stored bank-selection flag. The real provider remains the ticket's public.v_applicant_accounts_summary, referenced by separately owned PO-11809.

No fake records are installed in production. The conditional default adapter throws DataAccessResourceFailureException, so an enabled, authorized request returns 503 until a real adapter is supplied. Tests replace the boundary with Mockito. No table/view migration or new runtime configuration/dependency is introduced.

## Audit boundary

After successful response validation, the reader publishes an immutable event with actor ID, UTC Instant, normalized IP and deduplicated party IDs. It includes the Respondent even when the Applicant is an organisation, and includes the Applicant only when individual. It includes no personal field values or contacts. The listener invokes the audit port only AFTER_COMMIT, without fallback; rollback suppresses it. Empty identity sets produce zero calls. False/exception results preserve HTTP 200 and log fixed operation/correlation diagnostics without IPs, identifiers or raw exceptions.

The user rejected RM_PARTY, so this summary does not emit that provider type or substitute a misleading existing type. `ApplicantAccountAtAGlanceAudit` is an explicit asynchronous Consultation adapter boundary. A real provider mapping, grouping, call count and acceptance/persistence verification remain unresolved. Its conditional default returns false, producing a safe failure diagnostic instead of reporting successful delivery. Tests mock this boundary. Do not enable real successful reads in an environment until both adapters are integrated and provider logging is verified.

The existing full Applicant GET and its separate listener are preserved; this development does not resolve that older route's provider-type compatibility limitation.

## Verification and remaining work

Unit tests cover strict schema/serialization, source field exclusions, identity/version/branch mapping, controlled birthday and leap-year ages, payout/default rules, gate/admission failures, source result validation, immutable audit metadata, safe failures and fallback adapter replacement. HTTP integration tests use real Spring authentication, controller/service, schema validator and PostgreSQL-backed transaction lifecycle with mocked data-source/audit boundaries. They verify response and ETag behavior, errors, organization/individual events, post-commit dispatch and rollback suppression. PostgreSQL is transaction infrastructure here; no summary view is being tested.

Real view query semantics, deployed permission grants, actual provider delivery/persistence, consumer alignment, unavailable Common criteria/test guidance and external service LLD publication remain unverified. Full Common/Backend DoD and ticket AC6–AC10 closure are not claimed. Functional/smoke require a running service with the real adapters, authenticated actors and release gate configured. The implementation handoff records exact local checks and results.
