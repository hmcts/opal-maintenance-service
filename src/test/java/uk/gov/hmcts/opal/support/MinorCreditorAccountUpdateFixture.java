package uk.gov.hmcts.opal.support;

import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.beans.BeanUtils;
import org.springframework.test.util.ReflectionTestUtils;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;
import uk.gov.hmcts.opal.entity.PartyEntity;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateRequest;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsProjection;

import java.io.IOException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;

/** Real carriers and a Spring projection matching the synthetic update form. */
public final class MinorCreditorAccountUpdateFixture {

    public static final LocalDateTime BEFORE = LocalDateTime.of(2026, 12, 1, 10, 0);
    public static final JsonMapper JSON = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();

    private MinorCreditorAccountUpdateFixture() {
    }

    public static MinorCreditorAccountUpdateRequest request() throws IOException {
        try (var input = MinorCreditorAccountUpdateFixture.class.getResourceAsStream(
            "/account-details/minor-creditor-update-request.json")) {
            return JSON.readValue(input, MinorCreditorAccountUpdateRequest.class);
        }
    }

    public static CreditorAccountEntity account() {
        var party = new PartyEntity();
        party.setPartyId(957101L);
        party.setOrganisation(false);
        party.setTitle("Ms");
        party.setForenames("Sarah Louise");
        party.setSurname("Bennett");
        party.setAddressLine1("24 Willow Road");
        party.setAddressLine3("Worcester");
        party.setPostcode("WR1 2AB");
        party.setCountryId(957021L);
        party.setDateOfBirth(LocalDate.of(1985, 4, 17));
        party.setPrimaryEmailAddress("synthetic@example.invalid");
        party.setLastChangedDate(BEFORE);
        var account = BeanUtils.instantiateClass(CreditorAccountEntity.class);
        ReflectionTestUtils.setField(account, "creditorAccountId", 957001L);
        ReflectionTestUtils.setField(account, "businessUnitId", (short) 31971);
        ReflectionTestUtils.setField(account, "creditorAccountType", "MN");
        ReflectionTestUtils.setField(account, "versionNumber", 7L);
        ReflectionTestUtils.setField(account, "minorCreditorParty", party);
        account.setPayByBacs(false);
        account.setLastChangedDate(BEFORE);
        return account;
    }

    public static MinorCreditorAccountDetailsProjection projection(CreditorAccountEntity account) {
        var party = account.getMinorCreditorParty();
        var values = new HashMap<String, Object>();
        values.put("creditorAccountId", account.getCreditorAccountId());
        values.put("businessUnitId", account.getBusinessUnitId());
        values.put("versionNumber", account.getVersionNumber());
        values.put("partyId", party.getPartyId());
        values.put("organisation", party.getOrganisation());
        values.put("title", party.getTitle());
        values.put("forenames", party.getForenames());
        values.put("surname", party.getSurname());
        values.put("organisationName", party.getOrganisationName());
        values.put("addressLine1", party.getAddressLine1());
        values.put("addressLine2", party.getAddressLine2());
        values.put("addressLine3", party.getAddressLine3());
        values.put("addressLine4", party.getAddressLine4());
        values.put("addressLine5", party.getAddressLine5());
        values.put("postcode", party.getPostcode());
        values.put("countryId", party.getCountryId());
        values.put("countryName", "United Kingdom");
        values.put("bankAccountName", account.getBankAccountName());
        values.put("bankSortCode", account.getBankSortCode());
        values.put("bankAccountNumber", account.getBankAccountNumber());
        values.put("bankAccountReference", account.getBankAccountReference());
        values.put("nonUkBankDetail", account.getNonUkBankDetail());
        return MinorCreditorAccountDetailsFixture.projection(values);
    }
}
