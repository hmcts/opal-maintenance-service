package uk.gov.hmcts.opal.support;

import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsProjection;

import java.util.HashMap;
import java.util.Map;

public final class MinorCreditorAccountDetailsFixture {

    private MinorCreditorAccountDetailsFixture() {
    }

    public static Map<String, Object> values() {
        return new HashMap<>(Map.ofEntries(
            Map.entry("creditorAccountId", 956001L), Map.entry("businessUnitId", (short) 31004),
            Map.entry("versionNumber", 7L), Map.entry("partyId", 956011L),
            Map.entry("organisation", false), Map.entry("title", "Ms"),
            Map.entry("forenames", "Helen"), Map.entry("surname", "Carter"),
            Map.entry("addressLine1", "12 Orchard Way"), Map.entry("postcode", "CB2 1AB"),
            Map.entry("countryId", 956901L), Map.entry("countryName", "United Kingdom"),
            Map.entry("bankAccountName", "Helen Carter"), Map.entry("bankSortCode", "112233"),
            Map.entry("bankAccountNumber", "12345678"), Map.entry("bankAccountReference", "MAINTENANCE")));
    }

    public static MinorCreditorAccountDetailsProjection projection(Map<String, ?> values) {
        return new SpelAwareProxyProjectionFactory().createProjection(
            MinorCreditorAccountDetailsProjection.class, values);
    }
}
