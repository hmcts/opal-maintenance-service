package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.entity.CountryEntity;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyAlias;
import uk.gov.hmcts.opal.repository.CountryRepository;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.stored;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.typedRequest;

class RespondentAccountPartyReplacementValidatorTest {
    private final CountryRepository countries = mock(CountryRepository.class);
    private final Clock clock = Clock.fixed(Instant.parse("2026-11-30T12:00:00Z"), ZoneOffset.UTC);
    private final RespondentAccountPartyReplacementValidator validator =
        new RespondentAccountPartyReplacementValidator(countries, clock);

    @Test
    void storedFutureBirthDateCanBeCorrectedByAValidReplacement() {
        var previous = stored(java.util.Map.of("dateOfBirth", LocalDate.now(clock).plusDays(1)));
        assertThatCode(() -> validator.validateStored(previous.rows())).doesNotThrowAnyException();
        assertThatCode(() -> validator.validate(typedRequest().getRespondentAccountParty(), previous))
            .doesNotThrowAnyException();
    }

    @Test
    void danglingStoredCountryCannotSupplyAWriteComparison() {
        var values = new java.util.HashMap<String, Object>();
        values.put("joinedCountryId", null);
        assertThatThrownBy(() -> validator.validateStored(stored(values).rows()))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void duplicateStoredAliasPositionsCannotBeAmendedAmbiguously() {
        var first = stored().details();
        var second = stored(java.util.Map.of("aliasId", 930502L)).details();
        assertThatThrownBy(() -> validator.validateStored(List.of(first, second)))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void retainsUnchangedInactiveCountryAndAcceptsBirthToday() {
        var request = typedRequest().getRespondentAccountParty();
        request.getIndividualDetails().setDateOfBirth(LocalDate.of(2026, 11, 30));
        assertThatCode(() -> validator.validate(request, stored())).doesNotThrowAnyException();
    }

    @Test
    void rejectsBirthTomorrow() {
        var request = typedRequest().getRespondentAccountParty();
        request.getIndividualDetails().setDateOfBirth(LocalDate.of(2026, 12, 1));
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "9223372036854775808", "2.0", " ", "unknown"})
    void rejectsInvalidIdentifiersWithoutEchoingThem(String value) {
        var request = typedRequest().getRespondentAccountParty();
        request.getAddressDetails().setCountryId(value);
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class)
            .hasMessage("Invalid request. Invalid Respondent account party replacement");
    }

    @Test
    void changedCountryMustExistAndBeActiveWithoutRoundingItsId() {
        var request = typedRequest().getRespondentAccountParty();
        request.getAddressDetails().setCountryId("9007199254740993");
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        when(countries.findById(9007199254740993L)).thenReturn(Optional.of(
            CountryEntity.builder().countryId(9007199254740993L).active(false).build()));
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        when(countries.findById(9007199254740993L)).thenReturn(Optional.of(
            CountryEntity.builder().countryId(9007199254740993L).active(true).build()));
        assertThatCode(() -> validator.validate(request, stored())).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"AB123456C", "AB123456 ", "12Y34567"})
    void acceptsBothSourceNiFormats(String ni) {
        var request = typedRequest().getRespondentAccountParty();
        request.getIndividualDetails().setNationalInsuranceNumber(ni);
        assertThatCode(() -> validator.validate(request, stored())).doesNotThrowAnyException();
    }

    @Test
    void retainsReadableLegacyNiButRejectsNewMalformedNi() {
        var request = typedRequest().getRespondentAccountParty();
        request.getIndividualDetails().setNationalInsuranceNumber("LEGACY-NI");
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        var historical = stored(java.util.Map.of("nationalInsuranceNumber", "LEGACY-NI"));
        assertThatCode(() -> validator.validate(request, historical)).doesNotThrowAnyException();
    }

    @Test
    void requiresReasonOnlyWhenRestrictedAndPreservesUnchangedLongHistoricalReason() {
        var request = typedRequest().getRespondentAccountParty();
        request.getIndividualDetails().setRestrictPersonalInformation(true);
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        request.getIndividualDetails().setRestrictionReason("Safety concerns");
        assertThatCode(() -> validator.validate(request, stored())).doesNotThrowAnyException();
        request.getIndividualDetails().setRestrictionReason("R".repeat(251));
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        var historical = stored(java.util.Map.of("restrictionReason", "R".repeat(251)));
        assertThatCode(() -> validator.validate(request, historical)).doesNotThrowAnyException();
        request.getIndividualDetails().setRestrictPersonalInformation(false);
        assertThatThrownBy(() -> validator.validate(request, historical)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void aliasIdentityAndPositionMustBePreserved() {
        var request = typedRequest().getRespondentAccountParty();
        var alias = request.getIndividualDetails().getAliases().getFirst();
        alias.setSequenceNumber(2);
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        alias.setSequenceNumber(1);
        alias.setAliasId("930599");
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        alias.setAliasId(null);
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        alias.setSurname("Wilson");
        assertThatCode(() -> validator.validate(request, stored())).doesNotThrowAnyException();
    }

    @Test
    void rejectsDuplicateAliasesAndMoreThanFiveAndAllowsExplicitRemoval() {
        var request = typedRequest().getRespondentAccountParty();
        var alias = request.getIndividualDetails().getAliases().getFirst();
        request.getIndividualDetails().setAliases(List.of(alias, alias));
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        var many = new ArrayList<RespondentAccountReplacePartyAlias>();
        for (int sequence = 1; sequence <= 6; sequence++) {
            many.add(new RespondentAccountReplacePartyAlias().sequenceNumber(sequence)
                .forenames("Daniel").surname("Wilson"));
        }
        request.getIndividualDetails().setAliases(many);
        assertThatThrownBy(() -> validator.validate(request, stored())).isInstanceOf(OpalApiException.class);
        request.getIndividualDetails().setAliases(List.of());
        assertThatCode(() -> validator.validate(request, stored())).doesNotThrowAnyException();
    }
}
