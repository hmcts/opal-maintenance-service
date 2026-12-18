package uk.gov.hmcts.opal.validator;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import org.openapitools.jackson.nullable.JsonNullable;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyProjection;
import uk.gov.hmcts.opal.service.RespondentAccountPartyWriteState;
import uk.gov.hmcts.opal.exception.RequestValidationError;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAddress;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAlias;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyDetails;
import uk.gov.hmcts.opal.repository.CountryRepository;

import java.time.Clock;
import java.time.LocalDate;
import java.util.HashSet;
import java.util.List;
import java.util.stream.Stream;
import java.util.Objects;
import java.util.Set;

@Component
@RequiredArgsConstructor
public class RespondentAccountPartyReplacementValidator {

    private final CountryRepository countries;
    private final Clock clock;

    /** Checks the stored identities and fields needed to compare a complete replacement safely. */
    public void validateStored(List<RespondentAccountPartyProjection> rows) {
        if (rows.isEmpty() || rows.size() > 5) {
            throw invalidStored();
        }
        var row = rows.getFirst();
        requireStoredId(row.getRespondentAccountId());
        requireStoredId(row.getRespondentAccountPartyId());
        requireStoredReference(row.getExpectedPartyId(), row.getPartyId());
        if (!"Respondent".equals(row.getPartyAccountType()) || Boolean.TRUE.equals(row.getOrganisation())
            || row.getVersionNumber() == null || row.getVersionNumber() < 0
            || row.getRestrictPersonalInformation() == null
            || rows.stream().anyMatch(other -> !Objects.equals(
                row.getRespondentAccountPartyId(), other.getRespondentAccountPartyId()))) {
            throw invalidStored();
        }
        requireStoredText(row.getForenames(), row.getSurname(), row.getAddressLine1(), row.getCountryName());
        requireStoredReference(row.getCountryId(), row.getJoinedCountryId());
        if (Boolean.TRUE.equals(row.getRestrictPersonalInformation())) {
            requireStoredText(row.getRestrictionReason());
        }
        if (row.getDebtorDetailId() != null) {
            requireStoredReference(row.getDebtorDetailId(), row.getJoinedDebtorDetailId());
        }
        if (hasStoredEmployment(row)) {
            requireStoredText(row.getEmployerName(), row.getEmployerAddressLine1(), row.getEmployerCountryName());
            requireStoredReference(row.getEmployerCountryId(), row.getJoinedEmployerCountryId());
        }
        if (row.getThirdPartyContactId() != null) {
            requireStoredReference(row.getThirdPartyContactId(), row.getJoinedThirdPartyContactId());
            requireStoredText(row.getThirdPartyName(), row.getThirdPartyRelationship(), row.getThirdPartyAddressLine1(),
                row.getThirdPartyCountryName());
            requireStoredReference(row.getThirdPartyCountryId(), row.getJoinedThirdPartyCountryId());
        }
        validateStoredAliases(rows);
    }

    private static void validateStoredAliases(List<RespondentAccountPartyProjection> rows) {
        // A single null alias ID is the LEFT JOIN's empty alias list.
        if (rows.size() == 1 && rows.getFirst().getAliasId() == null) {
            return;
        }
        var ids = new HashSet<Long>();
        var positions = new HashSet<Integer>();
        for (var alias : rows) {
            requireStoredId(alias.getAliasId());
            if (!ids.add(alias.getAliasId()) || alias.getAliasSequenceNumber() == null
                || alias.getAliasSequenceNumber() < 1 || alias.getAliasSequenceNumber() > 5
                || !positions.add(alias.getAliasSequenceNumber()) || alias.getAliasOrganisationName() != null) {
                throw invalidStored();
            }
            requireStoredText(alias.getAliasForenames(), alias.getAliasSurname());
        }
    }

    private static boolean hasStoredEmployment(RespondentAccountPartyProjection row) {
        return Stream.of(row.getEmployerName(), row.getEmployerAddressLine1(), row.getEmployerAddressLine2(),
            row.getEmployerAddressLine3(), row.getEmployerAddressLine4(), row.getEmployerAddressLine5(),
            row.getEmployerPostcode(), row.getEmployerCountryId(), row.getEmployeeReference(),
            row.getEmployerEmailAddress(), row.getEmployerTelephoneNumber()).anyMatch(Objects::nonNull);
    }

    private static void requireStoredId(Long id) {
        if (id == null || id <= 0) {
            throw invalidStored();
        }
    }

    private static void requireStoredReference(Long expected, Long joined) {
        requireStoredId(expected);
        if (!Objects.equals(expected, joined)) {
            throw invalidStored();
        }
    }

    private static void requireStoredText(String... values) {
        if (Stream.of(values).anyMatch(value -> value == null || value.isBlank())) {
            throw invalidStored();
        }
    }

    private static IllegalStateException invalidStored() {
        return new IllegalStateException("Invalid Respondent account party");
    }

    public void validate(RespondentAccountReplacePartyDetails requested, RespondentAccountPartyWriteState stored) {
        if (!Objects.equals(positiveId(requested.getPartyId()), stored.details().getPartyId())) {
            throw invalid();
        }
        var individual = requested.getIndividualDetails();
        if (individual.getDateOfBirth() != null && individual.getDateOfBirth().isAfter(LocalDate.now(clock))) {
            throw invalid();
        }
        String ni = individual.getNationalInsuranceNumber();
        if (ni != null && !Objects.equals(ni, stored.details().getNationalInsuranceNumber())
              && !ni.matches("(?:[A-Z]{2}[0-9]{6}[A-Z ]|[0-9]{2}Y[0-9]{5})")) {
            throw invalid();
        }
        String reason = individual.getRestrictionReason();
        boolean restricted = Boolean.TRUE.equals(individual.getRestrictPersonalInformation());
        if ((restricted && (reason == null || reason.isBlank())) || (!restricted && reason != null)
              || (reason != null && reason.length() > 250 && !reason.equals(stored.details().getRestrictionReason()))) {
            throw invalid();
        }
        validateCountry(requested.getAddressDetails(), stored.details().getCountryId());
        var employment = value(requested.getEmploymentDetails());
        if (employment != null) {
            validateCountry(employment.getEmployerAddress(), stored.details().getEmployerCountryId());
        }
        var thirdParty = value(requested.getThirdPartyDetails());
        if (thirdParty != null) {
            validateCountry(thirdParty.getAddress(), stored.details().getThirdPartyCountryId());
        }
        validateAliases(requested, stored);
    }

    private void validateCountry(RespondentAccountReplacePartyAddress address, Long storedId) {
        Long id = positiveId(address.getCountryId());
        if (!id.equals(storedId) && countries.findById(id).filter(c -> Boolean.TRUE.equals(c.getActive())).isEmpty()) {
            throw invalid();
        }
    }

    private void validateAliases(RespondentAccountReplacePartyDetails requested,
                                 RespondentAccountPartyWriteState stored) {
        var aliases = requested.getIndividualDetails().getAliases();
        if (aliases == null || aliases.size() > 5) {
            throw invalid();
        }
        Set<Long> ids = new HashSet<>();
        Set<Integer> sequences = new HashSet<>();
        for (var alias : aliases) {
            if (alias.getSequenceNumber() == null || alias.getSequenceNumber() < 1 || alias.getSequenceNumber() > 5
                  || !sequences.add(alias.getSequenceNumber())) {
                throw invalid();
            }
            validateAliasIdentity(alias, stored, ids);
        }
    }

    private void validateAliasIdentity(RespondentAccountReplacePartyAlias alias,
                                       RespondentAccountPartyWriteState stored,
          Set<Long> ids) {
        if (alias.getAliasId() != null) {
            Long id = positiveId(alias.getAliasId());
            if (!ids.add(id) || stored.aliases().stream().noneMatch(old -> id.equals(old.getAliasId())
                  && Objects.equals(alias.getSequenceNumber(), old.getAliasSequenceNumber()))) {
                throw invalid();
            }
        } else if (stored.aliases().stream().anyMatch(old ->
              Objects.equals(alias.getSequenceNumber(), old.getAliasSequenceNumber())
                    && Objects.equals(alias.getForenames(), old.getAliasForenames())
                    && Objects.equals(alias.getSurname(), old.getAliasSurname()))) {
            // An unchanged alias must retain its identity rather than being deleted and recreated.
            throw invalid();
        }
    }

    public static Long positiveId(String input) {
        if (input == null || !input.matches("[0-9]+")) {
            throw invalid();
        }
        try {
            long id = Long.parseLong(input);
            if (id > 0) {
                return id;
            }
        } catch (NumberFormatException exception) {
            throw invalid();
        }
        throw invalid();
    }

    private static <T> T value(JsonNullable<T> wrapper) {
        return wrapper == null ? null : wrapper.orElse(null);
    }

    private static OpalApiException invalid() {
        return new OpalApiException(
              RequestValidationError.INVALID_REQUEST,
              "Invalid Respondent account party replacement");
    }
}
