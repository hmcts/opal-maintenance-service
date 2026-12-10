package uk.gov.hmcts.opal.repository;

/** Common account/Respondent context plus the selected editor's values for comparison and saved JSON mapping. */
public interface RespondentAccountCaseInformationProjection {
    Long getRespondentAccountId();

    Short getBusinessUnitId();

    Long getVersionNumber();

    String getCasefileType();

    String getAccountComment();

    String getRemoReference();

    String getCaReference();

    Long getRespondentPartyId();

    Long getAuthorityAssociationId();

    Long getCentralAuthorityId();

    String getCentralAuthorityName();
}
