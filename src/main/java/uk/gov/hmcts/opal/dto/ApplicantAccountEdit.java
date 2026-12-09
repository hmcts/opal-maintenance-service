package uk.gov.hmcts.opal.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.annotation.JsonNaming;

import java.time.LocalDate;
import java.util.List;

/** Values crossing the persistence boundary, separate from generated HTTP models. */
@JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
public record ApplicantAccountEdit(PartyDetails partyDetails, Address address, ContactDetails contactDetails,
                                   List<Alias> aliases, ThirdPartyDetails thirdPartyDetails,
                                   String bankAccountType, UkBankDetails ukBankDetails,
                                   NonUkBankDetails nonUkBankDetails) {
    public ApplicantAccountEdit {
        aliases = aliases == null ? null : List.copyOf(aliases);
    }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record PartyDetails(Boolean organisation, IndividualDetails individualDetails,
                               OrganisationDetails organisationDetails) { }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record IndividualDetails(String title, String forenames, String surname, LocalDate dateOfBirth,
                                    Boolean restrictPersonalInformation, String restrictionReason) { }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record OrganisationDetails(String organisationName, String foreignAuthorityReference) { }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Address(@JsonProperty("address_line_1") String addressLine1,
                          @JsonProperty("address_line_2") String addressLine2,
                          @JsonProperty("address_line_3") String addressLine3,
                          @JsonProperty("address_line_4") String addressLine4,
                          @JsonProperty("address_line_5") String addressLine5, String postcode, Long countryId) { }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ContactDetails(String primaryEmailAddress, String secondaryEmailAddress,
                                 String mainTelephoneNumber, String otherTelephoneNumber) { }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record Alias(Long aliasId, Integer sequenceNumber, String forenames, String surname,
                        String organisationName) { }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record ThirdPartyDetails(String name, String relationship, String reference, Address address) { }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record UkBankDetails(String accountName, String sortCode, String accountNumber,
                                String paymentReference) { }

    @JsonNaming(PropertyNamingStrategies.SnakeCaseStrategy.class)
    public record NonUkBankDetails(String accountName, String bicOrSwiftCode, String iban,
                                   String paymentReference, String bankName, String branchCodeOrSortCode,
                                   String accountNumber) { }
}
