package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.dto.ApplicantAccountData;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.exception.RequestValidationError;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.logging.ApplicantAccountAlterationPersonalDataLogging;
import uk.gov.hmcts.opal.mapper.ApplicantAccountMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountAmendmentRepository;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

@Service
@RequiredArgsConstructor
public class ApplicantAccountAmendmentService {
    private final ApplicantAccountAmendmentRepository mutations;
    private final ApplicantAccountRepository accounts;
    private final MaintenanceUserService users;
    private final ApplicantAccountAccess access;
    private final ApplicantAccountMapper mapper;
    private final AccountAmendmentAudit audit;
    private final ApplicantAccountAlterationPersonalDataLogging logging;
    private final IfMatchValidator versions;
    private final Clock clock;

    @Transactional
    public VersionedResponse<ApplicantAccountGetResponse> update(long accountId, String ifMatch, JsonNode form) {
        long expected = versions.parseIfMatch(ifMatch);
        var account = mutations.lockAccount(accountId);
        if (account == null) {
            throw new ApplicantAccountNotFoundException();
        }
        final var user = users.requireAuthorisedUser(account.businessUnitId(),
            MaintenancePermission.ACCOUNT_MAINTENANCE);
        if (account.version() == null || account.version() < 0 || account.version() == Long.MAX_VALUE) {
            throw new IllegalStateException("Invalid governing account version");
        }
        if (account.version() != expected) {
            throw new ResourceConflictException("The Applicant account version has changed");
        }
        mutations.lockGraph(accountId);
        var before = read(accountId);
        final long partyId = storedId(before.party(), "party_id");
        boolean organisation = before.party().path("organisation").asBoolean(false);
        if (!form.path("party_details").path("organisation").isBoolean()
            || form.path("party_details").path("organisation").asBoolean() != organisation) {
            throw invalid();
        }
        boolean bankingVisible = access.canViewBanking(account.businessUnitId());
        validateBanking(form, before, bankingVisible);
        Map<String, Object> party = partyValues(form, organisation);
        checkCountry((Long) party.get("country_id"));
        var aliases = organisation ? List.<JsonNode>of() : aliasValues(form, before.aliases());
        final boolean aliasChanged = !organisation && aliasesChanged(aliases, before.aliases());
        final boolean partyChanged = !changed(party, before.party()).isEmpty();
        Map<String, Object> partyChanges = writes(party, before.party());
        JsonNode contact = form.path("third_party_details");
        Long oldContactId = before.thirdParty().hasNonNull("third_party_contact_id")
            ? storedId(before.thirdParty(), "third_party_contact_id") : null;
        boolean contactChanged = false;
        boolean contactWritten = false;
        Map<String, Object> contactValues = null;
        if (!organisation) {
            contactValues = contact.isObject() ? contactValues(contact) : null;
            if (contactValues != null) {
                checkCountry((Long) contactValues.get("country"));
            }
            contactChanged = contactValues == null ? oldContactId != null
                : oldContactId == null || !changed(contactValues, before.thirdParty()).isEmpty();
            contactWritten = contactValues == null ? oldContactId != null
                : oldContactId == null || !writes(contactValues, before.thirdParty()).isEmpty();
        }
        // The account permission and governing version cover only this account, not other owners of shared rows.
        if ((!partyChanges.isEmpty() || aliasChanged) && mutations.partyIsShared(accountId, partyId)) {
            throw new ResourceConflictException("The Applicant party is shared with another account");
        }
        if (contactWritten && contactValues != null && oldContactId != null
            && mutations.contactIsShared(accountId, oldContactId)) {
            throw new ResourceConflictException("The Applicant contact is shared with another account");
        }
        audit.initialise(accountId);
        if (partyChanged) {
            partyChanges.put("last_changed_date", LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        }
        mutations.updateParty(partyId, partyChanges);
        if (aliasChanged) {
            replaceAliases(partyId, aliases, before.aliases());
        }
        var contactIds = new HashSet<Long>();
        if (contactWritten) {
            if (contactChanged && oldContactId != null) {
                contactIds.add(oldContactId);
            }
            Long resultingId = contactValues == null ? null : mutations.saveContact(oldContactId, contactValues);
            mutations.associateContact(accountId, resultingId);
            if (contactChanged && resultingId != null) {
                contactIds.add(resultingId);
            }
            if (oldContactId != null && resultingId == null) {
                mutations.removeUnreferencedContact(oldContactId);
            }
        }
        mutations.flush();
        audit.finalise(accountId, account.businessUnitId(), user);
        mutations.advanceVersion(accountId);
        mutations.flush();
        var response = mapper.toResponse(read(accountId), bankingVisible);
        Set<Long> partyIds = !organisation && (partyChanged || aliasChanged) ? Set.of(partyId) : Set.of();
        logging.publish(partyIds, contactIds, user, LogUtil.getOrCreateOpalOperationId());
        return new VersionedResponse<>(response, expected + 1);
    }

    private ApplicantAccountData read(long accountId) {
        var matches = accounts.findByAccountId(accountId);
        if (matches.size() != 1 || !matches.getFirst().party().isObject()) {
            throw new IllegalStateException("Missing or inconsistent Applicant association");
        }
        return matches.getFirst();
    }

    private void validateBanking(JsonNode form, ApplicantAccountData before, boolean visible) {
        JsonNode submitted = form.path("bank_account_type");
        if (submitted.isMissingNode()) {
            if (visible) {
                throw invalid();
            }
            return;
        }
        if (!visible || !submitted.isObject()) {
            throw new AccessDeniedException("Bank details are not amendable in this context");
        }
        // GAP-002 is explicitly unresolved: bank-view permission must not grant bank-amendment entitlement.
        var saved = mapper.toResponse(before, true).getApplicantAccountParty().getBankAccountType();
        if (!sameBanking(submitted, saved)) {
            throw new AccessDeniedException("Bank amendment entitlement has not been agreed");
        }
    }

    private boolean sameBanking(JsonNode submitted,
        uk.gov.hmcts.opal.generated.model.ApplicantAccountBankAccountType saved) {
        String kind = submitted.path("bank_account_type").asString();
        if (!kind.equals(saved.getBankAccountType().getValue())) {
            return false;
        }
        if ("None or not applicable".equals(kind)) {
            return true;
        }
        if ("UK Bank".equals(kind)) {
            var bank = saved.getUkBankDetails();
            JsonNode value = submitted.path("uk_bank_details");
            return bank != null && Objects.equals(text(value, "account_name"), bank.getAccountName())
                && Objects.equals(text(value, "sort_code").replace("-", ""), bank.getSortCode())
                && Objects.equals(text(value, "account_number"), bank.getAccountNumber())
                && Objects.equals(text(value, "payment_reference"), bank.getPaymentReference());
        }
        var bank = saved.getNonUkBankDetails();
        JsonNode value = submitted.path("non_uk_bank_details");
        return bank != null && equivalent(text(value, "account_name"), bank.getAccountName())
            && equivalent(text(value, "payment_reference"), bank.getPaymentReference())
            && equivalent(text(value, "bic_or_swift_code"), bank.getBicOrSwiftCode())
            && equivalent(text(value, "iban"), bank.getIban())
            && equivalent(text(value, "bank_name"), bank.getBankName())
            && equivalent(text(value, "branch_code_or_sort_code"), bank.getBranchCodeOrSortCode())
            && equivalent(text(value, "account_number"), bank.getAccountNumber());
    }

    private Map<String, Object> partyValues(JsonNode form, boolean organisation) {
        var result = new LinkedHashMap<String, Object>();
        JsonNode details = form.path("party_details")
            .path(organisation ? "organisation_details" : "individual_details");
        if (organisation) {
            copy(result, details, "organisation_name", "foreign_authority_reference");
        } else {
            copy(result, details, "title", "forenames", "surname", "restriction_reason");
            String birthDate = text(details, "date_of_birth");
            LocalDate date = birthDate == null ? null : LocalDate.parse(birthDate);
            if (date != null && date.isAfter(LocalDate.now(clock))) {
                throw invalid();
            }
            result.put("birth_date", date);
            boolean restricted = details.path("restrict_personal_information").asBoolean(false);
            result.put("restrict_personal_information", restricted);
            if (restricted && (text(details, "restriction_reason") == null
                || text(details, "restriction_reason").isBlank())) {
                throw invalid();
            }
            if (!restricted) {
                result.put("restriction_reason", null);
            }
        }
        JsonNode address = form.path("address");
        copy(result, address, "address_line_1", "address_line_2", "address_line_3", "address_line_4", "address_line_5",
            "postcode");
        result.put("country_id", inputId(address, "country"));
        JsonNode contact = form.path("contact_details");
        result.put("email_1", text(contact, "primary_email_address"));
        result.put("email_2", text(contact, "secondary_email_address"));
        result.put("main_telephone_number", text(contact, "main_telephone_number"));
        result.put("other_telephone_number", text(contact, "other_telephone_number"));
        return result;
    }

    private Map<String, Object> contactValues(JsonNode contact) {
        var result = new LinkedHashMap<String, Object>();
        result.put("name_organisation", text(contact, "third_party_name"));
        result.put("relationship", text(contact, "third_party_relationship"));
        result.put("reference", text(contact, "third_party_reference"));
        JsonNode address = contact.path("third_party_address");
        copy(result, address, "address_line_1", "address_line_2", "address_line_3", "address_line_4", "address_line_5",
            "postcode");
        result.put("country", inputId(address, "country"));
        return result;
    }

    private List<JsonNode> aliasValues(JsonNode form, JsonNode stored) {
        JsonNode aliases = form.path("party_details").path("individual_details").path("aliases");
        var result = new ArrayList<JsonNode>();
        var ids = new HashSet<Long>();
        var sequences = new HashSet<Integer>();
        for (JsonNode value : aliases) {
            int sequence = value.path("sequence_number").asInt();
            if (!sequences.add(sequence)) {
                throw invalid();
            }
            if (value.hasNonNull("alias_id")) {
                long id = inputId(value, "alias_id");
                JsonNode existing = null;
                for (JsonNode alias : stored) {
                    if (storedId(alias, "alias_id") == id) {
                        existing = alias;
                    }
                }
                if (!ids.add(id) || existing == null || existing.path("sequence_number").asInt() != sequence) {
                    throw invalid();
                }
            }
            result.add(value);
        }
        return result;
    }

    private boolean aliasesChanged(List<JsonNode> submitted, JsonNode stored) {
        if (submitted.size() != stored.size()) {
            return true;
        }
        for (JsonNode alias : submitted) {
            if (!alias.hasNonNull("alias_id")) {
                return true;
            }
            boolean matched = false;
            for (JsonNode old : stored) {
                if (inputId(alias, "alias_id") == storedId(old, "alias_id")) {
                    matched = equivalent(text(alias, "forenames"), text(old, "forenames"))
                        && equivalent(text(alias, "surname"), text(old, "surname"));
                }
            }
            if (!matched) {
                return true;
            }
        }
        return false;
    }

    private void replaceAliases(long partyId, List<JsonNode> submitted, JsonNode stored) {
        var retained = new HashSet<Long>();
        submitted.stream().filter(a -> a.hasNonNull("alias_id")).forEach(a -> retained.add(inputId(a, "alias_id")));
        for (JsonNode old : stored) {
            long id = storedId(old, "alias_id");
            if (!retained.contains(id)) {
                mutations.removeAlias(partyId, id);
            }
        }
        for (JsonNode alias : submitted) {
            mutations.saveAlias(partyId, alias.hasNonNull("alias_id") ? inputId(alias, "alias_id") : null,
                alias.path("sequence_number").asInt(), text(alias, "forenames"), text(alias, "surname"));
        }
    }

    private Map<String, Object> changed(Map<String, Object> values, JsonNode stored) {
        var result = new LinkedHashMap<String, Object>();
        values.forEach((name, value) -> {
            if (!equivalent(value, text(stored, name))) {
                result.put(name, value);
            }
        });
        return result;
    }

    private Map<String, Object> writes(Map<String, Object> values, JsonNode stored) {
        var result = new LinkedHashMap<String, Object>();
        values.forEach((name, value) -> {
            String old = text(stored, name);
            String replacement = value == null ? null : value.toString();
            if (!Objects.equals(replacement, old)) {
                result.put(name, value);
            }
        });
        return result;
    }

    private void checkCountry(Long id) {
        if (!mutations.countryExists(id)) {
            throw invalid();
        }
    }

    private static boolean equivalent(Object left, Object right) {
        String a = left == null ? "" : left.toString();
        String b = right == null ? "" : right.toString();
        return a.equals(b);
    }

    private static void copy(Map<String, Object> target, JsonNode source, String... fields) {
        for (String field : fields) {
            target.put(field, text(source, field));
        }
    }

    private static String text(JsonNode source, String field) {
        return source.hasNonNull(field) ? source.get(field).asString() : null;
    }

    private static long inputId(JsonNode node, String field) {
        try {
            long value = Long.parseLong(text(node, field));
            if (value <= 0) {
                throw invalid();
            }
            return value;
        } catch (NumberFormatException exception) {
            throw invalid();
        }
    }

    private static long storedId(JsonNode node, String field) {
        if (!node.path(field).isIntegralNumber() || !node.path(field).canConvertToLong()
            || node.path(field).asLong() <= 0) {
            throw new IllegalStateException("Invalid stored Applicant identity");
        }
        return node.path(field).asLong();
    }

    private static OpalApiException invalid() {
        return new OpalApiException(RequestValidationError.INVALID_REQUEST, "Invalid Applicant form");
    }
}
