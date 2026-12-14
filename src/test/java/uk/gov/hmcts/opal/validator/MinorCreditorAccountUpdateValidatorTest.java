package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.exception.ResourceConflictException;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateOrganisation;
import uk.gov.hmcts.opal.repository.CountryRepository;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.support.MinorCreditorAccountUpdateFixture;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class MinorCreditorAccountUpdateValidatorTest {

    private final CreditorAccountRepository accounts = mock(CreditorAccountRepository.class);
    private final CountryRepository countries = mock(CountryRepository.class);
    private MinorCreditorAccountUpdateValidator validator;

    @BeforeEach
    void prepare() {
        validator = new MinorCreditorAccountUpdateValidator(accounts, countries, new IfMatchValidator());
    }

    @Test
    void rejectsStaleVersionsBeforeAnUnchangedRequestCanBeAccepted() {
        assertThat(validator.checkCurrentVersion("\"7\"", 7L)).isEqualTo(7L);
        assertThatThrownBy(() -> validator.checkCurrentVersion("\"6\"", 7L))
            .isInstanceOf(ResourceConflictException.class).hasMessageNotContaining("Respondent");
        assertThatThrownBy(() -> validator.checkCurrentVersion("7", 7L)).isInstanceOf(OpalApiException.class);
        assertThatThrownBy(() -> validator.checkCurrentVersion("\"7\"", null))
            .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void matchesTheExistingPartyAndRejectsOverflowingIdentifiers() throws Exception {
        var account = MinorCreditorAccountUpdateFixture.account();
        var details = MinorCreditorAccountUpdateFixture.request().getMinorCreditorDetails();
        validator.validate(account, details, false);
        details.setPartyId("957102");
        assertThatThrownBy(() -> validator.validate(account, details, false)).isInstanceOf(OpalApiException.class);
        details.setPartyId("9223372036854775808");
        assertThatThrownBy(() -> validator.validate(account, details, false)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void allowsOrdinaryConversionButPreservesAnApplicantsType() throws Exception {
        var account = MinorCreditorAccountUpdateFixture.account();
        var details = MinorCreditorAccountUpdateFixture.request().getMinorCreditorDetails();
        details.getPartyDetails().organisation(true).individualDetails(null)
            .organisationDetails(new MinorCreditorAccountUpdateOrganisation().organisationName("Willow Support Trust"));
        assertThatCode(() -> validator.validate(account, details, false)).doesNotThrowAnyException();
        when(accounts.hasApplicantAssociation(957001L)).thenReturn(true);
        assertThatThrownBy(() -> validator.validate(account, details, false)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void permitsWithheldBankingOmissionWithoutTreatingItAsDeletion() throws Exception {
        var account = MinorCreditorAccountUpdateFixture.account();
        var details = MinorCreditorAccountUpdateFixture.request().getMinorCreditorDetails();
        details.setBankAccountDetails(null);
        assertThatCode(() -> validator.validate(account, details, false)).doesNotThrowAnyException();
        assertThatThrownBy(() -> validator.validate(account, details, true)).isInstanceOf(OpalApiException.class);
        details.setBankAccountDetails(MinorCreditorAccountUpdateFixture.request()
            .getMinorCreditorDetails().getBankAccountDetails());
        assertThatCode(() -> validator.validate(account, details, false)).doesNotThrowAnyException();
    }

    @Test
    void rejectsAnUnknownNewCountryWithoutChangingTheStoredReference() throws Exception {
        var account = MinorCreditorAccountUpdateFixture.account();
        var details = MinorCreditorAccountUpdateFixture.request().getMinorCreditorDetails();
        details.getAddressDetails().setCountryId("957022");
        assertThatThrownBy(() -> validator.validate(account, details, false)).isInstanceOf(OpalApiException.class);
        assertThat(account.getMinorCreditorParty().getCountryId()).isEqualTo(957021L);
        when(countries.existsById(957022L)).thenReturn(true);
        assertThatCode(() -> validator.validate(account, details, false)).doesNotThrowAnyException();
    }
}
