package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.openapitools.jackson.nullable.JsonNullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.authorisation.MinorCreditorBankDetailsAccess;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;
import uk.gov.hmcts.opal.entity.PartyEntity;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateBankAccount;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateNonUkBank;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateRequest;
import uk.gov.hmcts.opal.logging.MinorCreditorAccountAlterationLogger;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountDetailsMapper;
import uk.gov.hmcts.opal.repository.CreditorAccountAuditRepository;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsRepository;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountResponseValidator;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountUpdateValidator;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.ACCOUNT_MAINTENANCE;

/** Owns the complete Minor Creditor edit and its atomic data, version and amendment transaction. */
@Service
@RequiredArgsConstructor
public class MinorCreditorAccountUpdater {

    private static final List<String> NON_UK_PROPERTIES = List.of("account_name", "payment_reference",
        "bic_or_swift_code", "iban", "bank_name", "branch_code_or_sort_code", "account_number");

    private final CreditorAccountRepository accounts;
    private final MaintenanceUserService users;
    private final MinorCreditorAccountUpdateValidator validator;
    private final CreditorAccountAuditRepository audit;
    private final MinorCreditorAccountDetailsRepository details;
    private final MinorCreditorAccountBankDetailsReader bankReader;
    private final MinorCreditorBankDetailsAccess bankAccess;
    private final MinorCreditorAccountDetailsMapper mapper;
    private final MinorCreditorAccountResponseValidator responses;
    private final MinorCreditorAccountAlterationLogger alterations;
    private final EntityManager entityManager;
    private final ObjectMapper json;
    private final Clock clock;

    @Transactional
    public VersionedResponse<MinorCreditorAccountDetailsResponse> update(
        Long accountId, String ifMatch, MinorCreditorAccountUpdateRequest request) {

        // 1. Authorise the stored owner and reject stale edits before inspecting or accepting the submitted form.
        var account = accounts.findMinorCreditorById(accountId).orElseThrow(() -> notFound());
        var user = users.requireAuthorisedUser(account.getBusinessUnitId(), ACCOUNT_MAINTENANCE);
        long expectedVersion = validator.checkCurrentVersion(ifMatch, account.getVersionNumber());
        boolean bankingVisible = bankAccess.canView(account.getBusinessUnitId());
        var submitted = request.getMinorCreditorDetails();
        validator.validate(account, submitted, bankingVisible);

        // 2. Compare effective writable values. Withheld banking and unrelated Applicant data remain untouched.
        var party = account.getMinorCreditorParty();
        boolean partyChanged = partyChanged(party, submitted);
        boolean bankingChanged = bankingChanged(account, submitted.getBankAccountDetails());
        if (!partyChanged && !bankingChanged) {
            var unchanged = response(accountId, bankingVisible);
            // The projection is another READ COMMITTED statement; do not acknowledge an intervening save.
            if (unchanged.version() != expectedVersion) {
                throw new ResourceConflictException("Minor Creditor account changed since it was loaded");
            }
            return unchanged;
        }
        validateAmendmentMetadata(expectedVersion, user);
        final boolean individualAffected = !Boolean.TRUE.equals(party.getOrganisation())
            || !Boolean.TRUE.equals(submitted.getPartyDetails().isOrganisation());
        var occurredAt = clock.instant();
        var changedAt = LocalDateTime.ofInstant(occurredAt, ZoneOffset.UTC);

        // 3. Capture old values, save permitted changes, then record each changed audit item and its actor.
        audit.initialise(accountId);
        if (partyChanged) {
            applyParty(party, submitted);
            party.setLastChangedDate(changedAt);
        }
        if (bankingChanged) {
            applyBanking(account, submitted.getBankAccountDetails());
            account.setLastChangedDate(changedAt);
        }
        entityManager.flush();
        audit.finalise(accountId, account.getBusinessUnitId(), user.businessUnitUserId());

        // 4. The conditional root increment protects every write above; a race rolls the entire transaction back.
        accounts.advanceVersionIfCurrent(accountId, expectedVersion);
        var saved = response(accountId, bankingVisible);

        // 5. Queue metadata only. The listener publishes after commit; failed saves produce no Alteration.
        alterations.logAlteration(party.getPartyId(), individualAffected, user, occurredAt);
        return saved;
    }

    private static boolean partyChanged(PartyEntity party, MinorCreditorAccountUpdateDetails submitted) {
        var names = submitted.getPartyDetails();
        boolean organisation = Boolean.TRUE.equals(names.isOrganisation());
        var individual = optionalValue(names.getIndividualDetails());
        var company = optionalValue(names.getOrganisationDetails());
        var address = submitted.getAddressDetails();
        return Boolean.TRUE.equals(party.getOrganisation()) != organisation
            || differentText(party.getTitle(), organisation ? null : optionalValue(individual.getTitle()))
            || differentText(party.getForenames(), organisation ? null : individual.getForenames())
            || differentText(party.getSurname(), organisation ? null : individual.getSurname())
            || differentText(party.getOrganisationName(), organisation ? company.getOrganisationName() : null)
            || differentText(party.getAddressLine1(), address.getAddressLine1())
            || differentText(party.getAddressLine2(), optionalValue(address.getAddressLine2()))
            || differentText(party.getAddressLine3(), optionalValue(address.getAddressLine3()))
            || differentText(party.getAddressLine4(), optionalValue(address.getAddressLine4()))
            || differentText(party.getAddressLine5(), optionalValue(address.getAddressLine5()))
            || differentText(party.getPostcode(), optionalValue(address.getPostcode()))
            || !Objects.equals(party.getCountryId(), Long.valueOf(address.getCountryId()));
    }

    private boolean bankingChanged(CreditorAccountEntity account, MinorCreditorAccountUpdateBankAccount submitted) {
        if (submitted == null) {
            return false;
        }
        var storedNonUk = storedNonUk(account);
        return switch (submitted.getBankAccountType()) {
            case UK_BANK -> {
                var uk = optionalValue(submitted.getUkBankDetails());
                yield differentText(account.getBankAccountName(), uk.getAccountName())
                    || differentText(account.getBankSortCode(), uk.getSortCode().replace("-", ""))
                    || differentText(account.getBankAccountNumber(), uk.getAccountNumber())
                    || differentText(account.getBankAccountReference(), uk.getPaymentReference())
                    || hasNonUkBanking(storedNonUk);
            }
            // The read contract gives non-UK precedence over retained UK values on legacy accounts.
            case NON_UK_BANK -> !sameNonUkValues(storedNonUk,
                nonUkValues(optionalValue(submitted.getNonUkBankDetails())));
            case NONE_OR_NOT_APPLICABLE -> hasUkBanking(account) || hasNonUkBanking(storedNonUk);
        };
    }

    private static void applyParty(PartyEntity party, MinorCreditorAccountUpdateDetails submitted) {
        var names = submitted.getPartyDetails();
        boolean organisation = Boolean.TRUE.equals(names.isOrganisation());
        var individual = optionalValue(names.getIndividualDetails());
        var company = optionalValue(names.getOrganisationDetails());
        // Only the obsolete name branch is cleared; DOB/contact/restriction and other-form data are preserved.
        party.setOrganisation(organisation);
        party.setTitle(organisation ? null : optionalValue(individual.getTitle()));
        party.setForenames(organisation ? null : individual.getForenames());
        party.setSurname(organisation ? null : individual.getSurname());
        party.setOrganisationName(organisation ? company.getOrganisationName() : null);
        var address = submitted.getAddressDetails();
        party.setAddressLine1(address.getAddressLine1());
        party.setAddressLine2(optionalValue(address.getAddressLine2()));
        party.setAddressLine3(optionalValue(address.getAddressLine3()));
        party.setAddressLine4(optionalValue(address.getAddressLine4()));
        party.setAddressLine5(optionalValue(address.getAddressLine5()));
        party.setPostcode(optionalValue(address.getPostcode()));
        party.setCountryId(Long.valueOf(address.getCountryId()));
    }

    private void applyBanking(CreditorAccountEntity account, MinorCreditorAccountUpdateBankAccount submitted) {
        switch (submitted.getBankAccountType()) {
            case UK_BANK -> {
                var uk = optionalValue(submitted.getUkBankDetails());
                account.setBankAccountName(uk.getAccountName());
                account.setBankSortCode(uk.getSortCode().replace("-", ""));
                account.setBankAccountNumber(uk.getAccountNumber());
                account.setBankAccountReference(uk.getPaymentReference());
                account.setNonUkBankDetail(null);
                account.setPayByBacs(true);
            }
            case NON_UK_BANK -> {
                var previous = storedNonUk(account);
                var saved = previous != null && previous.isObject() ? (ObjectNode) previous.deepCopy()
                    : json.createObjectNode();
                var requested = nonUkValues(optionalValue(submitted.getNonUkBankDetails()));
                // Preserve unrelated stored JSON properties while replacing the seven supported banking items.
                NON_UK_PROPERTIES.forEach(field -> saved.set(field, requested.get(field)));
                account.setNonUkBankDetail(json.writeValueAsString(saved));
                clearUkBanking(account);
                account.setPayByBacs(false);
            }
            case NONE_OR_NOT_APPLICABLE -> {
                clearUkBanking(account);
                account.setNonUkBankDetail(null);
                account.setPayByBacs(false);
            }
        }
    }

    private ObjectNode nonUkValues(MinorCreditorAccountUpdateNonUkBank submitted) {
        return json.createObjectNode().put("account_name", submitted.getAccountName())
            .put("payment_reference", submitted.getPaymentReference())
            .put("bic_or_swift_code", optionalValue(submitted.getBicOrSwiftCode()))
            .put("iban", optionalValue(submitted.getIban()))
            .put("bank_name", optionalValue(submitted.getBankName()))
            .put("branch_code_or_sort_code", optionalValue(submitted.getBranchCodeOrSortCode()))
            .put("account_number", optionalValue(submitted.getAccountNumber()));
    }

    private JsonNode storedNonUk(CreditorAccountEntity account) {
        try {
            return account.getNonUkBankDetail() == null ? null : json.readTree(account.getNonUkBankDetail());
        } catch (JacksonException exception) {
            throw new IllegalStateException("Invalid stored Minor Creditor banking");
        }
    }

    private static boolean sameNonUkValues(JsonNode stored, ObjectNode submitted) {
        return stored != null && stored.isObject() && NON_UK_PROPERTIES.stream()
            .allMatch(field -> Objects.equals(optionalJsonValue(stored.get(field)),
                optionalJsonValue(submitted.get(field))));
    }

    private static JsonNode optionalJsonValue(JsonNode value) {
        return value == null || value.isNull() || value.isString() && value.asString().isEmpty() ? null : value;
    }

    private static boolean hasUkBanking(CreditorAccountEntity account) {
        return Stream.of(account.getBankAccountName(), account.getBankSortCode(), account.getBankAccountNumber(),
            account.getBankAccountReference()).anyMatch(Objects::nonNull);
    }

    private static boolean hasNonUkBanking(JsonNode value) {
        return value != null && !value.isNull() && !(value.isObject() && value.isEmpty());
    }

    private static void clearUkBanking(CreditorAccountEntity account) {
        account.setBankAccountName(null);
        account.setBankSortCode(null);
        account.setBankAccountNumber(null);
        account.setBankAccountReference(null);
    }

    private VersionedResponse<MinorCreditorAccountDetailsResponse> response(Long accountId, boolean bankingVisible) {
        var row = details.findDetails(accountId).orElseThrow(() -> notFound());
        var response = mapper.toResponse(row, bankReader.read(row, bankingVisible));
        responses.validate(response);
        return new VersionedResponse<>(response, row.getVersionNumber());
    }

    private static boolean differentText(String stored, String submitted) {
        return !Objects.equals(emptyToNull(stored), emptyToNull(submitted));
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }

    private static <T> T optionalValue(JsonNullable<T> value) {
        return value == null ? null : value.orElse(null);
    }

    private static void validateAmendmentMetadata(long expectedVersion, MaintenanceUser user) {
        if (expectedVersion == Long.MAX_VALUE || user.businessUnitUserId() == null
            || user.businessUnitUserId().isBlank() || user.businessUnitUserId().length() > 20) {
            throw new IllegalStateException("Minor Creditor amendment metadata is invalid");
        }
    }

    private static EntityNotFoundException notFound() {
        return new EntityNotFoundException("Minor Creditor account not found");
    }
}
