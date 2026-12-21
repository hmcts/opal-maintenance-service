package uk.gov.hmcts.opal.repository;

public interface MinorCreditorAccountAtAGlanceProjection {

    Long getCreditorAccountId();

    Long getVersionNumber();

    Long getPartyId();

    Long getCountryId();

    Long getRespondentAccountId();

    Long getRespondentPartyId();

    Short getBusinessUnitId();

    Boolean getOrganisation();

    Boolean getPayByBacs();

    Boolean getRespondentRestrictPersonalInformation();

    String getTitle();

    String getForenames();

    String getSurname();

    String getOrganisationName();

    String getAddressLine1();

    String getAddressLine2();

    String getAddressLine3();

    String getAddressLine4();

    String getAddressLine5();

    String getPostcode();

    String getCountryName();

    String getRespondentAccountNumber();

    String getRespondentTitle();

    String getRespondentForenames();

    String getRespondentSurname();
}
