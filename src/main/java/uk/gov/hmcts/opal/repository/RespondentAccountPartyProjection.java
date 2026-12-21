package uk.gov.hmcts.opal.repository;

import java.time.LocalDate;

public interface RespondentAccountPartyProjection {

    Long getRespondentAccountId();

    Long getRespondentAccountPartyId();

    Long getExpectedPartyId();

    Long getPartyId();

    Long getVersionNumber();

    Long getDebtorDetailId();

    Long getJoinedDebtorDetailId();

    Long getThirdPartyContactId();

    Long getJoinedThirdPartyContactId();

    Short getBusinessUnitId();

    Boolean getOrganisation();

    Boolean getRestrictPersonalInformation();

    String getPartyAccountType();

    String getTitle();

    String getForenames();

    String getSurname();

    String getNationalInsuranceNumber();

    String getOtherPersonalInformation();

    String getRestrictionReason();

    LocalDate getDateOfBirth();

    String getAddressLine1();

    String getAddressLine2();

    String getAddressLine3();

    String getAddressLine4();

    String getAddressLine5();

    String getPostcode();

    String getCountryName();

    Long getCountryId();

    Long getJoinedCountryId();

    String getEmployerAddressLine1();

    String getEmployerAddressLine2();

    String getEmployerAddressLine3();

    String getEmployerAddressLine4();

    String getEmployerAddressLine5();

    String getEmployerPostcode();

    String getEmployerCountryName();

    Long getEmployerCountryId();

    Long getJoinedEmployerCountryId();

    String getThirdPartyAddressLine1();

    String getThirdPartyAddressLine2();

    String getThirdPartyAddressLine3();

    String getThirdPartyAddressLine4();

    String getThirdPartyAddressLine5();

    String getThirdPartyPostcode();

    String getThirdPartyCountryName();

    Long getThirdPartyCountryId();

    Long getJoinedThirdPartyCountryId();

    String getPrimaryEmailAddress();

    String getSecondaryEmailAddress();

    String getMainTelephoneNumber();

    String getOtherTelephoneNumber();

    String getEmployerName();

    String getEmployeeReference();

    String getEmployerEmailAddress();

    String getEmployerTelephoneNumber();

    String getThirdPartyName();

    String getThirdPartyRelationship();

    String getThirdPartyReference();

    Long getAliasId();

    Integer getAliasSequenceNumber();

    String getAliasForenames();

    String getAliasSurname();

    String getAliasOrganisationName();

}
