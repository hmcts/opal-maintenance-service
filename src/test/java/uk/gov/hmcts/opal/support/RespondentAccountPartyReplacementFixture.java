package uk.gov.hmcts.opal.support;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyProjection;
import uk.gov.hmcts.opal.service.RespondentAccountPartyWriteState;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyRequest;

import java.time.LocalDate;
import java.util.List;
import java.util.HashMap;
import java.util.Map;

public final class RespondentAccountPartyReplacementFixture {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private RespondentAccountPartyReplacementFixture() {
    }

    public static RespondentAccountReplacePartyRequest typedRequest() {
        return JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build()
            .treeToValue(request(), RespondentAccountReplacePartyRequest.class);
    }

    public static RespondentAccountPartyWriteState stored() {
        return stored(Map.of());
    }

    public static RespondentAccountPartyWriteState stored(Map<String, Object> overrides) {
        Map<String, Object> values = new HashMap<>();
        values.put("respondentAccountId", 930001L);
        values.put("respondentAccountPartyId", 930101L);
        values.put("partyId", 930011L);
        values.put("expectedPartyId", 930011L);
        values.put("versionNumber", 7L);
        values.put("businessUnitId", (short) 31003);
        values.put("debtorDetailId", 930301L);
        values.put("joinedDebtorDetailId", 930301L);
        values.put("thirdPartyContactId", 930401L);
        values.put("joinedThirdPartyContactId", 930401L);
        values.put("organisation", false);
        values.put("partyAccountType", "Respondent");
        values.put("title", "Mr");
        values.put("forenames", "Daniel James");
        values.put("surname", "Turner");
        values.put("dateOfBirth", LocalDate.parse("1986-04-17"));
        values.put("nationalInsuranceNumber", "AB123456C");
        values.put("restrictPersonalInformation", false);
        values.put("otherPersonalInformation", "Prefers correspondence by email.");
        values.put("addressLine1", "34 Willow Road");
        values.put("addressLine2", "Edgbaston");
        values.put("addressLine3", "Birmingham");
        values.put("postcode", "B15 2QP");
        values.put("countryId", 2L);
        values.put("joinedCountryId", 2L);
        values.put("countryName", "United Kingdom");
        values.put("primaryEmailAddress", "daniel.turner@example.com");
        values.put("mainTelephoneNumber", "07700 900123");
        values.put("employerName", "Westbrook Engineering Ltd");
        values.put("employeeReference", "EMP-04217");
        values.put("employerEmailAddress", "payroll.westbrook@example.com");
        values.put("employerTelephoneNumber", "01632 960042");
        values.put("employerAddressLine1", "Unit 5");
        values.put("employerAddressLine2", "Riverside Business Park");
        values.put("employerAddressLine3", "Birmingham");
        values.put("employerPostcode", "B24 9QR");
        values.put("employerCountryId", 2L);
        values.put("joinedEmployerCountryId", 2L);
        values.put("employerCountryName", "United Kingdom");
        values.put("thirdPartyName", "Harriet Evans");
        values.put("thirdPartyRelationship", "Solicitor");
        values.put("thirdPartyReference", "HE/DT/2026/014");
        values.put("thirdPartyAddressLine1", "Kingswell Solicitors");
        values.put("thirdPartyAddressLine2", "18 Market Street");
        values.put("thirdPartyAddressLine3", "Birmingham");
        values.put("thirdPartyPostcode", "B3 2LF");
        values.put("thirdPartyCountryId", 2L);
        values.put("joinedThirdPartyCountryId", 2L);
        values.put("thirdPartyCountryName", "United Kingdom");
        values.put("aliasId", 930501L);
        values.put("aliasSequenceNumber", 1);
        values.put("aliasForenames", "Daniel James");
        values.put("aliasSurname", "Taylor");
        values.putAll(overrides);
        var row = new SpelAwareProxyProjectionFactory()
            .createProjection(RespondentAccountPartyProjection.class, values);
        return new RespondentAccountPartyWriteState(List.of(row));
    }

    public static ObjectNode request() {
        return (ObjectNode) JSON.readTree("""
            {
              "respondent_account_party": {
                "party_id": "930011",
                "individual_details": {
                  "title": "Mr",
                  "forenames": "Daniel James",
                  "surname": "Turner",
                  "date_of_birth": "1986-04-17",
                  "national_insurance_number": "AB123456C",
                  "other_personal_information": "Prefers correspondence by email.",
                  "restrict_personal_information": false,
                  "restriction_reason": null,
                  "aliases": [
                    {"alias_id": "930501", "sequence_number": 1, "forenames": "Daniel James", "surname": "Taylor"}
                  ]
                },
                "address_details": {
                  "address_line_1": "34 Willow Road",
                  "address_line_2": "Edgbaston",
                  "address_line_3": "Birmingham",
                  "address_line_4": null,
                  "address_line_5": null,
                  "postcode": "B15 2QP",
                  "country_id": "2"
                },
                "contact_details": {
                  "primary_email_address": "daniel.turner@example.com",
                  "secondary_email_address": null,
                  "main_telephone_number": "07700 900123",
                  "other_telephone_number": null
                },
                "employment_details": {
                  "employer_name": "Westbrook Engineering Ltd",
                  "employee_reference": "EMP-04217",
                  "employer_email_address": "payroll.westbrook@example.com",
                  "employer_telephone_number": "01632 960042",
                  "employer_address": {
                    "address_line_1": "Unit 5",
                    "address_line_2": "Riverside Business Park",
                    "address_line_3": "Birmingham",
                    "address_line_4": null,
                    "address_line_5": null,
                    "postcode": "B24 9QR",
                    "country_id": "2"
                  }
                },
                "third_party_details": {
                  "name": "Harriet Evans",
                  "relationship": "Solicitor",
                  "reference": "HE/DT/2026/014",
                  "address": {
                    "address_line_1": "Kingswell Solicitors",
                    "address_line_2": "18 Market Street",
                    "address_line_3": "Birmingham",
                    "address_line_4": null,
                    "address_line_5": null,
                    "postcode": "B3 2LF",
                    "country_id": "2"
                  }
                }
              }
            }
            """);
    }

    public static ObjectNode savedResponse() {
        var response = JSON.createObjectNode();
        response.put("respondent_account_id", "930001");
        response.put("version_number", "8");
        response.put("debtor_detail_id", "930301");
        response.put("third_party_contact_id", "930401");
        var party = (ObjectNode) request().get("respondent_account_party");
        response.set("respondent_account_party", party);
        party.put("respondent_account_party_id", "930101");
        ((ObjectNode) party.get("individual_details")).put("age", "40");
        for (String path : new String[] {"/address_details", "/employment_details/employer_address",
            "/third_party_details/address"}) {
            ((ObjectNode) party.at(path)).put("country_name", "United Kingdom");
        }
        removeNulls(response);
        return response;
    }

    private static void removeNulls(JsonNode value) {
        if (value instanceof ObjectNode object) {
            var absent = object.properties().stream().filter(entry -> entry.getValue().isNull())
                .map(Map.Entry::getKey).toList();
            absent.forEach(object::remove);
            object.properties().forEach(entry -> removeNulls(entry.getValue()));
        } else if (value.isArray()) {
            value.forEach(RespondentAccountPartyReplacementFixture::removeNulls);
        }
    }
}
