package uk.gov.hmcts.opal.validator;

import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyProjection;

import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/** Guards read-result rules that the database and outgoing response schema cannot establish. */
@Component
public class RespondentPartyValidator {

    public void validate(List<RespondentAccountPartyProjection> rows, LocalDate today) {
        // The service has already handled missing accounts/associations and owning-BU access.
        if (hasMultipleRespondentRelationships(rows)) {
            throw new IllegalStateException("Respondent account party is ambiguous");
        }

        // These source-only facts are not all represented in the individual Party response.
        if (!isExpectedIndividualRespondent(rows)) {
            throw new IllegalStateException("Invalid Respondent account party");
        }

        // A date format check cannot determine whether a DOB is later than this request's UTC date.
        var row = rows.getFirst();
        if (row.getDateOfBirth() != null && row.getDateOfBirth().isAfter(today)) {
            throw new IllegalStateException("Invalid Respondent date of birth");
        }
    }

    private static boolean hasMultipleRespondentRelationships(
        List<RespondentAccountPartyProjection> rows) {
        var row = rows.getFirst();
        return rows.stream()
            .anyMatch(candidate -> !hasSameRespondentRelationship(candidate, row));
    }

    private static boolean isExpectedIndividualRespondent(List<RespondentAccountPartyProjection> rows) {
        var row = rows.getFirst();
        return Objects.equals(row.getExpectedPartyId(), row.getPartyId())
            && "Respondent".equals(row.getPartyAccountType())
            && !Boolean.TRUE.equals(row.getOrganisation())
            && rows.stream().noneMatch(alias -> alias.getAliasOrganisationName() != null);
    }

    private static boolean hasSameRespondentRelationship(
        RespondentAccountPartyProjection candidate, RespondentAccountPartyProjection row
    ) {
        return Objects.equals(row.getRespondentAccountPartyId(), candidate.getRespondentAccountPartyId());
    }
}
