package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;

import java.util.List;

public interface RespondentAccountSummaryRepository extends Repository<RespondentAccountEntity, Long> {

    // Two projection rows detect ambiguity without loading an unbounded relationship result.
    @Query(value = """
        SELECT respondent_account_id AS "respondentAccountId",
               business_unit_id AS "businessUnitId",
               version_number AS "versionNumber",
               respondent_party_id AS "respondentPartyId",
               respondent_title AS "respondentTitle",
               respondent_forenames AS "respondentForenames",
               respondent_surname AS "respondentSurname",
               respondent_birth_date AS "respondentBirthDate",
               respondent_restrict_personal_information AS "respondentRestrictPersonalInformation",
               respondent_address_line_1 AS "respondentAddressLine1",
               respondent_address_line_2 AS "respondentAddressLine2",
               respondent_address_line_3 AS "respondentAddressLine3",
               respondent_address_line_4 AS "respondentAddressLine4",
               respondent_address_line_5 AS "respondentAddressLine5",
               respondent_postcode AS "respondentPostcode",
               respondent_country_id AS "respondentCountryId",
               respondent_country_name AS "respondentCountryName",
               respondent_primary_email_address AS "respondentPrimaryEmailAddress",
               applicant_account_party_id AS "applicantAccountPartyId",
               applicant_account_id AS "applicantAccountId",
               applicant_account_number AS "applicantAccountNumber",
               applicant_party_id AS "applicantPartyId",
               applicant_organisation AS "applicantOrganisation",
               applicant_title AS "applicantTitle",
               applicant_forenames AS "applicantForenames",
               applicant_surname AS "applicantSurname",
               applicant_organisation_name AS "applicantOrganisationName",
               applicant_restrict_personal_information AS "applicantRestrictPersonalInformation",
               account_comment AS "accountComment",
               central_authority_id AS "centralAuthorityId",
               central_authority_name AS "centralAuthorityName",
               remo_reference AS "remoReference",
               ca_reference AS "caReference"
          FROM public.v_respondent_accounts_summary
         WHERE respondent_account_id = :accountId
         LIMIT 2
        """, nativeQuery = true)
    List<RespondentAccountSummaryProjection> findSummaries(@Param("accountId") Long accountId);
}
