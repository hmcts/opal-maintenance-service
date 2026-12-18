package uk.gov.hmcts.opal.validator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateDetails;
import uk.gov.hmcts.opal.repository.CountryRepository;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;

import java.util.Objects;

import static uk.gov.hmcts.opal.exception.RequestValidationError.INVALID_REQUEST;

/** Validates submitted identity and rules that depend on the current stored account. */
@Component
@RequiredArgsConstructor
public class MinorCreditorAccountUpdateValidator {

    private final CreditorAccountRepository accounts;
    private final CountryRepository countries;
    private final IfMatchValidator versions;

    public long checkCurrentVersion(String ifMatch, Long storedVersion) {
        long expected = versions.parseIfMatch(ifMatch);
        if (storedVersion == null || storedVersion < 0) {
            throw new IllegalStateException("Minor Creditor account has no governing version");
        }
        if (storedVersion != expected) {
            throw new ResourceConflictException("Minor Creditor account changed since it was loaded");
        }
        return expected;
    }

    public void validate(CreditorAccountEntity account, MinorCreditorAccountUpdateDetails request,
                         boolean bankingVisible) {
        var party = account.getMinorCreditorParty();
        if (party == null) {
            throw new IllegalStateException("Minor Creditor account has no Party");
        }
        if (!Objects.equals(party.getPartyId(), identifier(request.getPartyId()))) {
            throw invalid();
        }

        boolean changingType = Boolean.TRUE.equals(party.getOrganisation())
            != Boolean.TRUE.equals(request.getPartyDetails().isOrganisation());
        if (changingType && accounts.hasApplicantAssociation(account.getCreditorAccountId())) {
            throw invalid();
        }

        long countryId = identifier(request.getAddressDetails().getCountryId());
        // The existing reference is already protected by its FK; resolve newly supplied choices explicitly.
        if (!Objects.equals(party.getCountryId(), countryId) && !countries.existsById(countryId)) {
            throw invalid();
        }

        // Visibility controls completeness of the loaded form, not permission to submit a banking amendment.
        if (bankingVisible && request.getBankAccountDetails() == null) {
            throw invalid();
        }
    }

    private static long identifier(String value) {
        if (value == null || !value.matches("[1-9][0-9]*")) {
            throw invalid();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            throw invalid();
        }
    }

    private static OpalApiException invalid() {
        return new OpalApiException(INVALID_REQUEST, "Invalid Minor Creditor account details");
    }
}
