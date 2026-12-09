# Applicant account details GET

`GET /applicant-accounts/{applicantAccountId}` retrieves published Applicant details for display and editor prepopulation. The creditor account ID is the only request parameter; there is no Respondent selector. This document records the repository-local implementation, not external LLD publication or frontend approval.

## Access and release boundary

The nontransactional `ApplicantAccountService` evaluates `release-1c-rm-account-details` with false fallback before requesting a database transaction. Disabled or unresolved returns the shared 404 Feature Disabled response. Normal authentication remains required.

Account access requires Search and View Accounts (existing permission 6) in at least one Maintenance Business Unit. Banking visibility provisionally reuses existing View Creditor BACS (11), held in the creditor account's owning Maintenance Business Unit. A Fines-domain grant or a bank grant in another BU does not grant banking access. Lack of bank permission preserves the 200 response while omitting bank type and both banking objects.

Permission 11 follows the earlier local record of a user reuse decision. The refreshed TDIA proposes RM_VIEW_CREDITOR_BANK_DETAILS without a confirmed numeric identity or BU policy. That proposal is not silently allocated or provisioned by this endpoint. Confirm the effective RM permission/BU policy and actual User Service grants before rollout. No User Service changes or role grants are included.

## Read and response mapping

`ApplicantAccountReader` opens one read-only REPEATABLE_READ transaction. It finds at most two `respondent_account_parties` rows where `associated_account_id` equals the requested creditor ID and `association_type = 'Applicant'`. No matches return 404. Multiple matches return a sanitized 500 without selecting either row. The linked Respondent and relationship IDs come from that row; the party comes from the requested creditor account's `minor_creditor_party_id`.

The immutable JPA read entities access the existing `creditor_accounts`, `parties`, `aliases` and optional `third_party_contact` tables. Aliases sort by sequence and ID. Country identifiers refer to existing country reference data. Nothing is updated by this GET. Before event publication, the mapped representation is validated against the existing cached bundled OpenAPI schema. Invalid stored data produces a sanitized 500 and zero processing events; schema/parser diagnostics are discarded. Withheld banking is absent before validation and cannot invalidate an otherwise valid non-banking response.

The resource-owned OpenAPI contract is `src/main/resources/openapi/ApplicantAccount.yaml`. Response fields use snake_case:

| Field | Contract |
| --- | --- |
| respondent_account_id | Mandatory decimal String derived from the Applicant association. |
| applicant_account_party | Exactly one object. |
| applicant_account_id | Creditor ID as a decimal String. |
| applicant_account_party_id | Relationship ID as a distinct decimal String. |
| party_id | Party ID as a distinct decimal String. |
| account_number / applicant_party_type | Stored account number / Applicant relationship role. |
| party_details | Organisation flag and exactly one individual/organisation details object. |
| address / contact_details | Stored international address with country_id and available contacts. |
| aliases | Individual-only array preserving String alias IDs and sequence, with either forenames/surname or organisation_name per alias. |
| third_party_details | Individual-only contact with String contact ID, relationship, reference and address. |
| bank_account_type | Entitled users only: Non-UK Bank, UK Bank, or None or not applicable. |
| uk_bank_details / non_uk_bank_details | Only the selected populated branch; both absent without entitlement or when neither populated. |
| version / ETag | Numeric body version and quoted HTTP ETag from the requested creditor_accounts.version_number. |

Individual age is a response-only completed-years String, based on the server UTC date. An unrestricted individual does not expose a stale restriction reason. Organisations return foreign authority reference and omit individual details, aliases, restrictions and third-party details.

Each returned alias preserves the name shape accepted by publication, independently of the owning party's organisation flag. An individual Applicant may therefore have an organisation-name alias. Individual-name aliases omit organisation_name; organisation-name aliases omit forenames and surname. Alias IDs and sequence numbers remain mandatory, and the array remains ordered by sequence then ID.

Non-UK details take precedence when populated. Otherwise any populated UK bank column selects UK banking; neither populated selects None or not applicable. Invalid stored non-UK JSON shapes fail with a sanitized 500; parser diagnostics and banking values are not exposed.

This checkout's publication procedure writes main/other telephone input to `telephone_home` and `telephone_mobile`; the GET uses those current physical columns. The TDIA's separately owned contact-column migration must be coordinated with both publication and these mappings when delivered. No migration is introduced here.

The logical API specifies semantics and cardinality but leaves exact JSON paths/schema blank. The concrete wire names/nesting above are implementation choices that need consumer alignment; no remote contract approval is claimed. Missing or negative account versions return 409 rather than inventing an ETag.

## Error behavior

| Condition | Response |
| --- | --- |
| Invalid path type/nonpositive ID | Shared 400 Problem Details. |
| Missing authentication / missing account-view grant | Shared 401 / 403. |
| Disabled/unavailable release flag | Shared 404 Feature Disabled; no database transaction required. |
| No Applicant association or no creditor account | Shared 404 Entity Not Found, detail The requested entity could not be found, safe reason Applicant account not found. |
| Conflicting Applicant associations / missing party / invalid banking shape | Shared 500 internal-server-error with fixed safe detail. |
| Missing/negative creditor version | 409 applicant-version-unavailable. |
| Database unavailable, including connection acquisition | Shared 503 database-unavailable. |

Errors use application/problem+json and shared correlation metadata. Failed reads produce no successful-processing event.

## Personal-data processing

The reader publishes `ApplicantAccountPersonalDataEvent` inside its transaction only after mapping a representation containing identifiable individuals. The event has immutable deduplicated ID sets, authenticated user ID, normalized request IP and server Instant. It contains no returned names, addresses, banking values, note text or amendment values.

`ApplicantAccountPersonalDataLoggingListener` runs AFTER_COMMIT, without fallback execution. Rollback suppresses publication. It sends exactly one `LoggingService.personalDataAccessLogAsync` call per successful representation containing individuals, using:

- businessIdentifier: View Account Details - Applicant
- category: CONSULTATION
- createdBy: authenticated ID with OPAL_USER_ID
- createdAt: event time converted to UTC
- ipAddress: normalized request IP, falling back to the servlet remote address
- individuals: sorted RM_PARTY identifiers for returned individual Applicants, followed by sorted RM_THIRD_PARTY_CONTACT identifiers for their returned associated contacts

A representation with no identifiable individuals produces zero calls. Returning an organisation does not return its individual-only third-party record. The response contains no Respondent or Minor Creditor personal details merely because their IDs are associated with the account, so those parties are not logged as processed.

The integration's IdentifierType interface supports producer-defined live identifier types. Remote logging-service acceptance of these exact types remains unverified because its governing LLD was unavailable to the context workflow. Confirm that integration contract before rollout. Draft-casefile identifier types are not reused.

A false/exception transport result preserves HTTP 200. Diagnostics contain fixed operation text and correlation metadata, with no raw exception payload, request IP, personal or banking values.

## Verification and delivery boundary

`ApplicantAccountGetIntegrationTest` exercises the generated HTTP contract against disposable PostgreSQL: identity/ETag ownership, unchanged stored data, aliases, organisation/individual branches, banking selection/omission, authorization, flag fallback, invalid IDs, missing/conflicting associations, unavailable version/database, transaction acquisition, logging transport failure and rollback suppression. Unit tests pin mapping, permission/domain/BU rules, exact identifier payload and safe diagnostics.

No schema/routine/seed contract is changed; database behavior is read-only. Existing database-owned suites remain the owners of unchanged objects. Build and targeted test outcomes are recorded in the implementation handoff, not implied by this document.

External Common acceptance/LLD verification, actual environment grants, rollout policy and consumer wire-contract agreement remain outstanding. Functional/smoke runs require a suitable running service and authentication/dependencies. QA, external publication, deployment and ticket closure are not claimed.
