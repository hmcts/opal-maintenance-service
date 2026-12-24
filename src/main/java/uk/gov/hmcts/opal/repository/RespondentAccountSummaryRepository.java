package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;

import java.util.List;

public interface RespondentAccountSummaryRepository extends Repository<RespondentAccountEntity, Long> {

    // Start at the account so its owning BU can be authorised even when the view lacks a required party.
    // A second row is enough to detect multiple matching authorities.
    @Query(value = """
        SELECT a.respondent_account_id AS "respondentAccountId",
               a.business_unit_id AS "businessUnitId",
               a.version_number AS "versionNumber",
               v.respondent_party_id AS "respondentPartyId",
               v.respondent_title AS "respondentTitle",
               v.respondent_forenames AS "respondentForenames",
               v.respondent_surname AS "respondentSurname",
               v.respondent_birth_date AS "respondentBirthDate",
               v.respondent_restrict_personal_information AS "respondentRestrictPersonalInformation",
               v.respondent_address_line_1 AS "respondentAddressLine1",
               v.respondent_address_line_2 AS "respondentAddressLine2",
               v.respondent_address_line_3 AS "respondentAddressLine3",
               v.respondent_address_line_4 AS "respondentAddressLine4",
               v.respondent_address_line_5 AS "respondentAddressLine5",
               v.respondent_postcode AS "respondentPostcode",
               v.respondent_country_id AS "respondentCountryId",
               country.country_name AS "respondentCountryName",
               v.respondent_email_1 AS "respondentPrimaryEmailAddress",
               applicant_link.respondent_account_party_id AS "applicantAccountPartyId",
               v.applicant_account_id AS "applicantAccountId",
               v.applicant_account_number AS "applicantAccountNumber",
               v.applicant_party_id AS "applicantPartyId",
               v.applicant_organisation AS "applicantOrganisation",
               v.applicant_title AS "applicantTitle",
               v.applicant_forenames AS "applicantForenames",
               v.applicant_surname AS "applicantSurname",
               v.applicant_organisation_name AS "applicantOrganisationName",
               v.applicant_restrict_personal_information AS "applicantRestrictPersonalInformation",
               v.account_comment AS "accountComment",
               v.central_authority_id AS "centralAuthorityId",
               v.central_authority_name AS "centralAuthorityName",
               v.remo_reference AS "remoReference",
               v.ca_reference AS "caReference"
          FROM public.respondent_accounts a
          LEFT JOIN public.v_respondent_accounts_summary v ON v.respondent_account_id = a.respondent_account_id
          LEFT JOIN public.countries country ON country.country_id = v.respondent_country_id
          LEFT JOIN public.respondent_account_parties applicant_link
                 ON applicant_link.respondent_account_id = a.respondent_account_id
                AND applicant_link.association_type = 'Applicant'
                AND applicant_link.associated_account_id = v.applicant_account_id
         WHERE a.respondent_account_id = :accountId
         LIMIT 2
        """, nativeQuery = true)
    List<RespondentAccountSummaryProjection> findSummaries(@Param("accountId") Long accountId);
}
