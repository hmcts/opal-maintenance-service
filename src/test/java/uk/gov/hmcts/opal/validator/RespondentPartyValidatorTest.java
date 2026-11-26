package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyProjection;

import java.time.LocalDate;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyFixture.row;

class RespondentPartyValidatorTest {

    private static final LocalDate TODAY = LocalDate.parse("2026-03-01");

    private final RespondentPartyValidator validator = new RespondentPartyValidator();

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 5})
    void acceptsOneRespondentWithSavedAliases(int count) {
        assertThatCode(() -> validator.validate(aliasRows(count), TODAY)).doesNotThrowAnyException();
    }

    @Test
    void rejectsDifferentRespondentRelationshipsEvenWhenTheyReferenceTheSameParty() {
        assertThatThrownBy(() -> validator.validate(List.of(row(Map.of()),
            row(Map.of("respondentAccountPartyId", 920102L))), TODAY))
            .isInstanceOf(IllegalStateException.class).hasMessage("Respondent account party is ambiguous");
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {"Minor Creditor", ""})
    void rejectsWrongOrMissingPartyType(String type) {
        rejects(Collections.singletonMap("partyAccountType", type));
    }

    @Test
    void rejectsWrongPartyTarget() {
        rejects(Map.of("expectedPartyId", 929999L));
    }

    @Test
    void rejectsUnresolvedPartyTarget() {
        rejects(Collections.singletonMap("partyId", null));
    }

    @Test
    void rejectsOrganisationParty() {
        rejects(Map.of("organisation", true));
    }

    @Test
    void rejectsOrganisationAliasEvenWhenIndividualNamesAreAlsoPresent() {
        rejects(Map.of("aliasId", 920201L, "aliasSequenceNumber", 1, "aliasForenames", "James",
            "aliasSurname", "Taylor", "aliasOrganisationName", "Example Organisation"));
    }

    @Test
    void rejectsFutureDateOfBirth() {
        assertThatThrownBy(() -> validator.validate(
            List.of(row(Map.of("dateOfBirth", TODAY.plusDays(1)))), TODAY))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid Respondent date of birth").hasNoCause();
    }

    private void rejects(Map<String, Object> values) {
        assertThatThrownBy(() -> validator.validate(List.of(row(values)), TODAY))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid Respondent account party").hasNoCause();
    }

    private static List<RespondentAccountPartyProjection> aliasRows(int count) {
        if (count == 0) {
            return List.of(row(Map.of()));
        }
        return IntStream.range(0, count).mapToObj(i -> row(Map.of("aliasId", 920201L + i,
            "aliasSequenceNumber", 1, "aliasForenames", "James", "aliasSurname", "Taylor"))).toList();
    }
}
