package uk.gov.hmcts.opal.repository;

/** The existing account, its creditor Party and its address country for the details read. */
public interface MinorCreditorAccountDetailsProjection {

    Long getCreditorAccountId();

    Short getBusinessUnitId();

    Long getVersionNumber();

    Long getPartyId();

    Boolean getOrganisation();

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

    Long getCountryId();

    String getCountryName();

    String getBankAccountName();

    String getBankSortCode();

    String getBankAccountNumber();

    String getBankAccountReference();

    String getNonUkBankDetail();
}
