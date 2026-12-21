package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.Test;
import uk.gov.hmcts.opal.entity.AliasEntity;
import uk.gov.hmcts.opal.entity.DebtorDetailEntity;
import uk.gov.hmcts.opal.entity.PartyEntity;
import uk.gov.hmcts.opal.entity.ThirdPartyContactEntity;

import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;
import static uk.gov.hmcts.opal.support.RespondentAccountPartyReplacementFixture.typedRequest;

class RespondentAccountPartyReplacementMapperTest {
    private final RespondentAccountPartyReplacementMapper mapper = new RespondentAccountPartyReplacementMapperImpl();

    @Test
    void replacesEveryEditablePartyFieldIncludingNullsButKeepsIdentityAndTimestamp() {
        var request = typedRequest().getRespondentAccountParty();
        request.getIndividualDetails().setTitle(null);
        request.getIndividualDetails().setDateOfBirth(null);
        request.getIndividualDetails().setNationalInsuranceNumber(null);
        request.contactDetails(null);
        var target = new PartyEntity();
        target.setPartyId(930011L);
        target.setTitle("Mr");
        target.setPrimaryEmailAddress("previous@example.com");
        target.setAddressLine5("Previous address");
        var timestamp = LocalDateTime.of(2026, 11, 1, 9, 0);
        target.setLastChangedDate(timestamp);
        mapper.replaceParty(request, target);
        assertThat(target.getPartyId()).isEqualTo(930011);
        assertThat(target.getLastChangedDate()).isEqualTo(timestamp);
        assertThat(target.getForenames()).isEqualTo("Daniel James");
        assertThat(target.getSurname()).isEqualTo("Turner");
        assertThat(target.getTitle()).isNull();
        assertThat(target.getDateOfBirth()).isNull();
        assertThat(target.getNationalInsuranceNumber()).isNull();
        assertThat(target.getPrimaryEmailAddress()).isNull();
        assertThat(target.getAddressLine5()).isNull();
        assertThat(target.getCountryId()).isEqualTo(2);
    }

    @Test
    void removingEmploymentPreservesSubmittedOtherInformationAndClearsEmployerColumns() {
        var request = typedRequest().getRespondentAccountParty();
        request.employmentDetails(null);
        var target = new DebtorDetailEntity();
        target.setDebtorDetailId(930301L);
        target.setEmployerName("Previous employer");
        target.setEmployerCountryId(2L);
        mapper.replaceDebtor(request, target);
        assertThat(target.getDebtorDetailId()).isEqualTo(930301);
        assertThat(target.getEmployerName()).isNull();
        assertThat(target.getEmployerCountryId()).isNull();
        assertThat(target.getOtherPersonalInformation()).isEqualTo("Prefers correspondence by email.");
        request.getIndividualDetails().setOtherPersonalInformation(null);
        mapper.replaceDebtor(request, target);
        assertThat(target.getOtherPersonalInformation()).isNull();
    }

    @Test
    void mapsGeneratedChildFieldsWithoutOverwritingTheirIdentities() {
        var request = typedRequest().getRespondentAccountParty();
        var contact = new ThirdPartyContactEntity();
        contact.setThirdPartyContactId(930401L);
        mapper.replaceThirdParty(request.getThirdPartyDetails().orElse(null), contact);
        assertThat(contact.getThirdPartyContactId()).isEqualTo(930401);
        assertThat(contact.getNameOrganisation()).isEqualTo("Harriet Evans");
        assertThat(contact.getCountryId()).isEqualTo(2);
        var alias = new AliasEntity();
        alias.setAliasId(930501L);
        alias.setPartyId(930011L);
        mapper.replaceAlias(request.getIndividualDetails().getAliases().getFirst(), alias);
        assertThat(alias.getAliasId()).isEqualTo(930501);
        assertThat(alias.getPartyId()).isEqualTo(930011);
        assertThat(alias.getSequenceNumber()).isEqualTo(1);
        assertThat(alias.getSurname()).isEqualTo("Taylor");
    }
}
