package uk.gov.hmcts.opal.repository;

import java.time.LocalDate;

public interface RespondentAccountSummaryProjection {

    Long getRespondentAccountId();

    Short getBusinessUnitId();

    Long getVersionNumber();

    Long getRespondentPartyId();

    String getRespondentTitle();

    String getRespondentForenames();

    String getRespondentSurname();

    LocalDate getRespondentBirthDate();

    Boolean getRespondentRestrictPersonalInformation();

    String getRespondentAddressLine1();

    String getRespondentAddressLine2();

    String getRespondentAddressLine3();

    String getRespondentAddressLine4();

    String getRespondentAddressLine5();

    String getRespondentPostcode();

    Long getRespondentCountryId();

    String getRespondentCountryName();

    String getRespondentPrimaryEmailAddress();

    Long getApplicantAccountPartyId();

    Long getApplicantAccountId();

    String getApplicantAccountNumber();

    Long getApplicantPartyId();

    Boolean getApplicantOrganisation();

    String getApplicantTitle();

    String getApplicantForenames();

    String getApplicantSurname();

    String getApplicantOrganisationName();

    Boolean getApplicantRestrictPersonalInformation();

    String getAccountComment();

    Long getCentralAuthorityId();

    String getCentralAuthorityName();

    String getRemoReference();

    String getCaReference();
}
