package uk.gov.hmcts.opal.support;

import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyProjection;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;

public final class RespondentAccountPartyFixture {
    private RespondentAccountPartyFixture() {
    }

    public static RespondentAccountPartyProjection row(Map<String, Object> overrides) {
        Map<String, Object> values = new HashMap<>();
        values.put("respondentAccountId", 920001L);
        values.put("respondentAccountPartyId", 920101L);
        values.put("expectedPartyId", 920011L);
        values.put("partyId", 920011L);
        values.put("versionNumber", 7L);
        values.put("debtorDetailId", 920301L);
        values.put("joinedDebtorDetailId", 920301L);
        values.put("thirdPartyContactId", 920401L);
        values.put("joinedThirdPartyContactId", 920401L);
        values.put("businessUnitId", (short) 31002);
        values.put("organisation", false);
        values.put("restrictPersonalInformation", true);
        values.put("partyAccountType", "Respondent");
        values.put("title", "Mr");
        values.put("forenames", "Synthetic");
        values.put("surname", "Respondent");
        values.put("nationalInsuranceNumber", "Synthetic nationalInsuranceNumber");
        values.put("otherPersonalInformation", "Synthetic otherPersonalInformation");
        values.put("restrictionReason", "Synthetic restrictionReason");
        values.put("dateOfBirth", LocalDate.parse("2000-03-01"));
        values.put("addressLine1", "Synthetic addressLine1");
        values.put("addressLine2", "Synthetic addressLine2");
        values.put("addressLine3", "Synthetic addressLine3");
        values.put("addressLine4", "Synthetic addressLine4");
        values.put("addressLine5", "Synthetic addressLine5");
        values.put("postcode", "Synthetic postcode");
        values.put("countryName", "Synthetic countryName");
        values.put("countryId", 920021L);
        values.put("joinedCountryId", 920021L);
        values.put("employerAddressLine1", "Synthetic employerAddressLine1");
        values.put("employerAddressLine2", "Synthetic employerAddressLine2");
        values.put("employerAddressLine3", "Synthetic employerAddressLine3");
        values.put("employerAddressLine4", "Synthetic employerAddressLine4");
        values.put("employerAddressLine5", "Synthetic employerAddressLine5");
        values.put("employerPostcode", "Synthetic employerPostcode");
        values.put("employerCountryName", "Synthetic employerCountryName");
        values.put("employerCountryId", 920022L);
        values.put("joinedEmployerCountryId", 920022L);
        values.put("thirdPartyAddressLine1", "Synthetic thirdPartyAddressLine1");
        values.put("thirdPartyAddressLine2", "Synthetic thirdPartyAddressLine2");
        values.put("thirdPartyAddressLine3", "Synthetic thirdPartyAddressLine3");
        values.put("thirdPartyAddressLine4", "Synthetic thirdPartyAddressLine4");
        values.put("thirdPartyAddressLine5", "Synthetic thirdPartyAddressLine5");
        values.put("thirdPartyPostcode", "Synthetic thirdPartyPostcode");
        values.put("thirdPartyCountryName", "Synthetic thirdPartyCountryName");
        values.put("thirdPartyCountryId", 920023L);
        values.put("joinedThirdPartyCountryId", 920023L);
        values.put("primaryEmailAddress", "primary@example.com");
        values.put("secondaryEmailAddress", "secondary@example.com");
        values.put("mainTelephoneNumber", "Synthetic mainTelephoneNumber");
        values.put("otherTelephoneNumber", "Synthetic otherTelephoneNumber");
        values.put("employerName", "Synthetic employerName");
        values.put("employeeReference", "Synthetic employeeReference");
        values.put("employerEmailAddress", "employer@example.com");
        values.put("employerTelephoneNumber", "Synthetic employerTelephoneNumber");
        values.put("thirdPartyName", "Synthetic thirdPartyName");
        values.put("thirdPartyRelationship", "Synthetic thirdPartyRelationship");
        values.put("thirdPartyReference", "Synthetic thirdPartyReference");
        values.putAll(overrides);
        return new SpelAwareProxyProjectionFactory().createProjection(RespondentAccountPartyProjection.class, values);
    }

    public static Map<String, Object> withoutEmployment() {
        Map<String, Object> values = new HashMap<>();
        values.put("employerAddressLine1", null);
        values.put("employerAddressLine2", null);
        values.put("employerAddressLine3", null);
        values.put("employerAddressLine4", null);
        values.put("employerAddressLine5", null);
        values.put("employerPostcode", null);
        values.put("employerCountryName", null);
        values.put("employerCountryId", null);
        values.put("joinedEmployerCountryId", null);
        values.put("employerName", null);
        values.put("employeeReference", null);
        values.put("employerEmailAddress", null);
        values.put("employerTelephoneNumber", null);
        return values;
    }
}
