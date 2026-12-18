# Replace Respondent Account Party

Maintenance Service LLD supplement for PO-11786. This records the implemented
consumer and its verified provisional DB contract. Actual DB-team delivery
and canonical external LLD publication/readback remain pending; this local
supplement does not claim that external acceptance.

## Contract and ownership

`PUT /respondent-accounts/{respondentAccountId}/respondent-account-party`
returns the complete saved Party representation with HTTP 200 and the quoted
Respondent account DB version in `ETag`. The body duplicates that version as
`version_number`. All IDs/version are decimal strings on the wire and Java
`Long` internally; BU is `Short`, alias sequence is `Integer`.

The owning account is locked and Account Maintenance permission **7** checked in
its stored BU. A caller BU header cannot grant access. The backend resolves
that account's sole `Respondent` association; its associated Party must match
`party_id`. Missing accounts or Respondent associations return 404, a different
Party ID or stale version 409, duplicate stored Respondents/alias positions 500.
The flag `release-1c-rm-account-details` must be explicitly true; false or
unavailable returns 404 Feature Disabled before DB access for a valid request.

Source ownership stays in `openapi/RespondentAccount.yaml`. New generated
`RespondentAccountReplaceParty*` models keep this write contract separate from
the existing sparse GET models. The original bytes are validated through
`@OpenApiRequest` before binding; this preserves omitted-versus-null checks.
`x-required-nullable` opts these new nullable members out of generated `@NotNull`
without relaxing raw-schema presence. Existing GET response contracts stay intact.

## Full replacement and FE alignment

Every writable member below is required, including business-optional members.
Use explicit JSON `null` to clear an optional value/group. Omission is 400.
An empty alias list removes all aliases; null/missing aliases are 400.

| Object | Required non-null values | Required nullable values |
| --- | --- | --- |
| Root | respondent_account_party | — |
| Party | party_id, individual_details, address_details | contact_details, employment_details, third_party_details |
| Individual | forenames, surname, restrict_personal_information, aliases | title, date_of_birth, national_insurance_number, other_personal_information, restriction_reason |
| Address | address_line_1, country_id | address_line_2–5, postcode |
| Contact | — | primary_email_address, secondary_email_address, main_telephone_number, other_telephone_number |
| Employment | employer_name, employer_address | employee_reference, employer_email_address, employer_telephone_number |
| Third party | name, relationship, address | reference |
| Alias | sequence_number, forenames, surname | alias_id is omitted for a genuinely new alias; retained aliases require it |

The approved complete-form interpretation supersedes the earlier proposal that
omission could clear values. API/FE owners must align the logical schema and
client payload: always send the full matrix, use null for clearing, [] for alias
removal. No external consumer agreement or FE implementation change is claimed.
GET-to-write conversion adds absent optional writable members as null and removes
age, Country names, relationship ID, root version/child IDs, timestamps and actor
metadata. Obtain the governing version from GET's ETag for If-Match.

Retained aliases keep their ID and position 1–5. Reject duplicate IDs/positions,
foreign IDs and an unchanged idless alias at the same stored position. New aliases
omit alias_id. Populated strings retain their spelling/spacing; optional blank
strings become null. Removing employment preserves separately submitted other
personal information and the existing debtor ID. A third-party removal unlinks
the contact from this account without deleting it.

New/changed Country choices must exist and be active; an unchanged historical
Country remains usable. New/changed NI follows the two source formats
AANNNNNNA (final letter may be a space) or NNYNNNNN; readable unchanged legacy NI
is retained. DOB may be null/today, never future. Restriction true needs a nonblank
reason; false needs null. New/changed reasons are limited to 250 characters;
unchanged readable longer historical reasons remain retainable.

Storage widths: title20, names/aliases50, address35, postcode10, telephone35,
email80, NI10, other information200, employer name50/reference35 and third-party
name/relationship/reference40. The FE's narrower address/email/alias input limits
(30/76/40) are an explicit alignment issue; supported stored values are not
silently truncated or made impossible to retain.

The following fictional development example uses the owned integration fixtures:

```json
{
  "respondent_account_party": {
    "party_id": "930011",
    "individual_details": {
      "title": "Mr",
      "forenames": "Daniel James",
      "surname": "Turner",
      "date_of_birth": "1986-04-17",
      "national_insurance_number": "AB123456C",
      "other_personal_information": "Prefers correspondence by email.",
      "restrict_personal_information": false,
      "restriction_reason": null,
      "aliases": [
        {
          "alias_id": "930501",
          "sequence_number": 1,
          "forenames": "Daniel James",
          "surname": "Taylor"
        }
      ]
    },
    "address_details": {
      "address_line_1": "34 Willow Road",
      "address_line_2": "Edgbaston",
      "address_line_3": "Birmingham",
      "address_line_4": null,
      "address_line_5": null,
      "postcode": "B15 2QP",
      "country_id": "930021"
    },
    "contact_details": {
      "primary_email_address": "daniel.turner@example.com",
      "secondary_email_address": null,
      "main_telephone_number": "07700 900123",
      "other_telephone_number": null
    },
    "employment_details": {
      "employer_name": "Westbrook Engineering Ltd",
      "employee_reference": "EMP-04217",
      "employer_email_address": "payroll.westbrook@example.com",
      "employer_telephone_number": "01632 960042",
      "employer_address": {
        "address_line_1": "Unit 5",
        "address_line_2": "Riverside Business Park",
        "address_line_3": "Birmingham",
        "address_line_4": null,
        "address_line_5": null,
        "postcode": "B24 9QR",
        "country_id": "930021"
      }
    },
    "third_party_details": {
      "name": "Harriet Evans",
      "relationship": "Solicitor",
      "reference": "HE/DT/2026/014",
      "address": {
        "address_line_1": "Kingswell Solicitors",
        "address_line_2": "18 Market Street",
        "address_line_3": "Birmingham",
        "address_line_4": null,
        "address_line_5": null,
        "postcode": "B3 2LF",
        "country_id": "930021"
      }
    }
  }
}
```

## Preparation, state and mapping boundaries

The account-only PUT takes no relationship ID from the client. Resolve the sole
Respondent association using the account ID and role, then compare its Party ID
with the submitted party_id. The preserved relationship ID remains response data.
The retired compound PUT route is not registered.

`RespondentAccountPartyWriteState` keeps a copied list of the loaded native
projection rows for before/after comparison. It does not duplicate every Party
field in another flat DTO. Existing stored integrity checks, including unique
write alias positions, live in the replacement validator. They remain separate
from incoming schema/business validation; a valid replacement can correct a
stored future DOB rather than applying the GET's future-DOB read guard first.

`RespondentAccountPartyRequestNormalizer` prepares optional blanks explicitly
before validation and comparison. Its intermediate helpers are private.
`RespondentAccountPartyReplacementMapper` maps validated request DTOs into managed
entities; simple MapStruct implementation hooks are protected. The Party mapper
maps ordered DB rows directly to either GET or PUT JSON DTOs, sharing its private
and protected field/alias/Age conversions. No assembler or public
GET-response-to-PUT-response conversion is used.

The Alteration logger reads participant IDs from the validated saved response;
only the previous third-party ID is supplied separately for removal logging.
It records changed groups, not merely returned groups. The existing after-commit
listener retains publication and safe failure isolation. HTTP HEAD/304 decisions
used by Consultation logging do not govern committed Alteration events.

## Persistence, concurrency and amendments

`RespondentAccountPartyReplacementService` owns one configured JPA
transaction/connection. `RespondentAccountPartyLockService` acquires the account
and child locks with `MANDATORY` propagation, requiring that existing transaction.
Returning from the locking service keeps the locks held until the replacement
commits or rolls back. Authorisation, version checks, writes and auditing remain
in the replacement service, in this order:

1. Lock account, authorise and check identity/cardinality. Parse one strong quoted
   non-negative DB version in If-Match and check the stored version before child
   reads or unchanged-form handling. Lock Party, aliases in ID order, debtor and
   third-party records. Capture the authorised database projection rows as the write before-state.
2. Normalise, validate and compare effective values. Unchanged forms return the
   current version with no mutation, timestamp, amendment or Alteration event.
   A stale no-op still conflicts. Null contact and all-null contact are equivalent.
3. Respondent Parties and their aliases belong to one Respondent account; the
   application does not share them. Reject effective in-place Debtor Details or
   third-party contact changes when those records are referenced by another
   account, including Creditor contact references across BUs. Unchanged shared
   details and account-only third-party unlink remain allowed.
4. Call `p_audit_initialise`, apply whitelisted managed JPA changes, retain IDs,
   reconcile aliases, generate IDs for new children and update root links.
5. Flush, call `p_audit_finalise`, then compare-and-set root version once.
   The shared `RespondentAccountEntity` maps PUT and PATCH to one managed account.
   Its version and native child links are read-only to JPA; no automatic
   `@Version` increment occurs during the earlier flush. After successful CAS,
   the repository refreshes the managed account's version and links instead of
   evicting it. PostgreSQL retains the transaction lock; saved output comes from
   a fresh projection read.
6. Read the saved rows and map them directly to the PUT response through
   `RespondentAccountPartyMapper.toReplacementResponse`. Validate the packaged
   response schema, then let `RespondentAccountAlterationLogger` select the
   changed participants and queue immutable metadata. Commit before publication.

The PUT never invokes the GET service or emits Consultation. No-op and changed
PUTs always return 200, including when If-None-Match is present. Root version
protects child-only changes as well as Party changes; malformed/missing If-Match
is 400, stale 409. Overflow or invalid stored metadata fails without committing.
The Respondent association is trusted to identify an individual Respondent, so
PUT does not repeat stored Party account-type/organisation or alias-organisation
checks. The writable request remains individual-only; request validation and
the submitted Party/retained alias identity checks remain in place.
Supported writers must follow this account/child lock protocol and preserve
exclusive Respondent Party ownership. Concurrent changes to Debtor Details or
third-party contact sharing are outside this concurrency proof; reconcile any
such actual writer before production acceptance.

Effective Party-column changes set `parties.last_changed_date` to server UTC.
Alias/employer/other-information/third-party-only changes do not touch it.
Other personal information is persisted on debtor_detail; restriction reason on
Parties. Both are excluded from business amendment items.

Exact DB-owned provider signatures (IN only; no internal commit):

```sql
public.p_audit_initialise(BIGINT, public.t_associated_record_type_enum)
public.p_audit_finalise(BIGINT, public.t_associated_record_type_enum,
                        SMALLINT, VARCHAR(20), VARCHAR(30))
```

Calls bind the account ID, fixed `respondent_accounts` enum, stored BU,
authenticated BU user ID (not global ID), and function `ACCOUNT_DETAILS`.
The session temp snapshot belongs to the caller transaction. Initialisation,
flush, finalisation, catalogue resolution, version, response or commit failures
roll back all account/related data, timestamps and history and publish no Alteration.
Raw procedure diagnostics are replaced by fixed safe server messages without
retaining the unsafe cause. No request/personal/banking/amendment values are logged.

| Field codes | Business amendment items |
| --- | --- |
| 1–4 | Combined title/name, DOB, NI, restriction flag |
| 5–11 | Address lines, postcode, Country |
| 12–15 | Primary/secondary emails and main/other telephone |
| 16–20 | Combined alias names by stable position 1–5 |
| 21–31 | Employer name/reference/contact/address/Country |
| 32–41 | Third-party name/relationship/reference/address/Country |

Compare Country IDs but store Country names; Boolean text is Yes/No, dates have
consistent date-only formatting, combined names use trimmed single separators,
and optional empty/null values are equivalent. Missing/ambiguous field mapping
aborts the save. Other-info/reason changes can advance the version without a
business amendment row, while still logging the affected personal-data group.

## Alteration mapping and failure behaviour

`RespondentAccountAlterationEvent` copies/deduplicates only typed IDs and
safe metadata before commit. `AFTER_COMMIT`, fallback disabled, publishes once
per changed nonempty group:

| Changed values | Business identifier | Individual identifier |
| --- | --- | --- |
| Party, aliases or other information | Amend Respondent Details - Respondent | RM_PARTY_ID / saved party_id |
| Employment | Amend Respondent Details - Employer | RM_DEBTOR_DETAIL_ID / saved debtor_detail_id |
| Third-party details/unlink | Amend Respondent Details - Third Party | RM_THIRD_PARTY_CONTACT_ID / saved or unlinked previous third_party_contact_id |

Category is ALTERATION; created_by is authenticated global userId as OPAL_USER_ID,
created_at server UTC, IP from authenticated request context. Unlink uses the
previous affected contact ID. No Applicant mapping is allowed. Counts are 0 for
no-op/rejection/rollback, 1 for one mapped group, up to 3 for all groups; repeated
IDs within a category collapse. Events contain no names, contacts, NI, banking,
notes/comments or amendment values. Publication false/runtime failure logs only
fixed operation and correlation, preserves 200/data/history/version and never
replays the update or waits for Logging consumer storage.

## Delivery, recovery and verification

No production Flyway migration, dependency, Helm setting, flag default, queue,
role seed or unrelated endpoint change is introduced. The test-only shared SQL
provider lives under src/dbUnitTest and is copied only to integration resources;
it is absent from the application jar. It refuses partial/unowned providers and
supplies only provisional Respondent audit semantics/codes (not full DB delivery).

Strict integration contexts validate the managed model before `@Sql` can run.
A test-classpath-only, integration-profile Flyway `AFTER_MIGRATE` callback supplies
the existing two-column telephone fixture before Hibernate when ddl-auto=validate.
It preserves compatible columns and rejects partial/incompatible shapes. This is
provisional test setup outside Flyway history; production startup and schema
validation remain dependent on actual DB delivery. The full publication graph
suite keeps its original validation settings and assertions.

The DB team owns actual telephone columns, catalogue, tables, view, procedures
and migration fresh/upgrade evidence. Deliver/verify those first, rerun consumer
suites against their exact revision, then release this backend behind the flag.
Disable the flag/redeploy the prior consumer to roll back; preserve committed
business history and do not reverse applied migrations or recreate the local
isolated tmpfs database. Native root-writer tests and PO-11801 HTTP overlap tests prove the shared
version mechanism against the provisional provider, including actual PATCH/PUT
requests with each operation winning and the stale writer rolling back. Canonical Maintenance LLD target/publication/readback could
not be established through available authorised tools; this supplement is the
scoped local draft for that update.

Evidence is in the packaged-schema/Bean Validation unit tests, JPA write tests,
AccountDetailsTransactionIntegrationTest, RespondentAccountPartyPutIntegrationTest
and the two owning audit pgTAP suites. Local private AC evidence/Postman/manual
results live under am/tickets/PO-11786 (ignored, never application resources).
The saved PUT response includes generated IDs and derived age/Country names;
absent optional response members are omitted. The shared exception handler in
The shared library returns 406 for unsupported response formats; no local
Respondent exception advice is needed. Existing 415 handling is retained.

## Rebase onto current master, 14 December 2026

Master supplies `amendment_fields` through immutable V1_67. The provisional test
provider now reuses that table and preserves its identity and unrelated rows;
only the remaining history/view/procedure objects are fixture-owned. Catalogue
rows supplied by the fixture remain test data, not production reference-data
delivery. The current master shared-library version is retained rather than the
historical rollback pin. No applied migration is edited or recreated.
