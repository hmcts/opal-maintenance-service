package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;

import java.util.List;

public interface RespondentAccountPartyRepository extends Repository<RespondentAccountEntity, Long> {

    // Preserve the owning account for authorization even when it has no Respondent association.
    // Six rows expose either an over-limit alias list or a second Respondent relationship.
    @Query(value = """
        SELECT a.respondent_account_id AS "respondentAccountId",
               r.respondent_account_party_id AS "respondentAccountPartyId",
               r.associated_account_id AS "expectedPartyId",
               p.party_id AS "partyId",
               a.version_number AS "versionNumber",
               a.debtor_detail_id AS "debtorDetailId",
               d.debtor_detail_id AS "joinedDebtorDetailId",
               a.third_party_contact_id AS "thirdPartyContactId",
               t.third_party_contact_id AS "joinedThirdPartyContactId",
               a.business_unit_id AS "businessUnitId",
               p.organisation AS "organisation",
               p.restrict_personal_information AS "restrictPersonalInformation",
               CAST(p.account_type AS text) AS "partyAccountType",
               p.title AS "title",
               p.forenames AS "forenames",
               p.surname AS "surname",
               p.national_insurance_number AS "nationalInsuranceNumber",
               d.other_personal_information AS "otherPersonalInformation",
               p.restriction_reason AS "restrictionReason",
               p.birth_date AS "dateOfBirth",
               p.address_line_1 AS "addressLine1",
               p.address_line_2 AS "addressLine2",
               p.address_line_3 AS "addressLine3",
               p.address_line_4 AS "addressLine4",
               p.address_line_5 AS "addressLine5",
               p.postcode AS "postcode",
               c.country_name AS "countryName",
               p.country_id AS "countryId",
               c.country_id AS "joinedCountryId",
               d.employer_address_line_1 AS "employerAddressLine1",
               d.employer_address_line_2 AS "employerAddressLine2",
               d.employer_address_line_3 AS "employerAddressLine3",
               d.employer_address_line_4 AS "employerAddressLine4",
               d.employer_address_line_5 AS "employerAddressLine5",
               d.employer_postcode AS "employerPostcode",
               ec.country_name AS "employerCountryName",
               d.employer_country_id AS "employerCountryId",
               ec.country_id AS "joinedEmployerCountryId",
               t.address_line_1 AS "thirdPartyAddressLine1",
               t.address_line_2 AS "thirdPartyAddressLine2",
               t.address_line_3 AS "thirdPartyAddressLine3",
               t.address_line_4 AS "thirdPartyAddressLine4",
               t.address_line_5 AS "thirdPartyAddressLine5",
               t.postcode AS "thirdPartyPostcode",
               tc.country_name AS "thirdPartyCountryName",
               t.country AS "thirdPartyCountryId",
               tc.country_id AS "joinedThirdPartyCountryId",
               p.email_1 AS "primaryEmailAddress",
               p.email_2 AS "secondaryEmailAddress",
               p.main_telephone_number AS "mainTelephoneNumber",
               p.other_telephone_number AS "otherTelephoneNumber",
               d.employer_name AS "employerName",
               d.employee_reference AS "employeeReference",
               d.employer_email AS "employerEmailAddress",
               d.employer_telephone AS "employerTelephoneNumber",
               t.name_organisation AS "thirdPartyName",
               t.relationship AS "thirdPartyRelationship",
               t.reference AS "thirdPartyReference",
               al.alias_id AS "aliasId",
               al.sequence_number AS "aliasSequenceNumber",
               al.forenames AS "aliasForenames",
               al.surname AS "aliasSurname",
               al.organisation_name AS "aliasOrganisationName"
          FROM public.respondent_accounts a
          LEFT JOIN public.respondent_account_parties r
            ON r.respondent_account_id = a.respondent_account_id
           AND r.association_type = 'Respondent'
          LEFT JOIN public.parties p ON p.party_id = r.associated_account_id
          LEFT JOIN public.debtor_detail d ON d.debtor_detail_id = a.debtor_detail_id
          LEFT JOIN public.third_party_contact t ON t.third_party_contact_id = a.third_party_contact_id
          LEFT JOIN public.countries c ON c.country_id = p.country_id
          LEFT JOIN public.countries ec ON ec.country_id = d.employer_country_id
          LEFT JOIN public.countries tc ON tc.country_id = t.country
          LEFT JOIN public.aliases al ON al.party_id = p.party_id
         WHERE a.respondent_account_id = :accountId
         ORDER BY r.respondent_account_party_id, al.sequence_number, al.alias_id
         LIMIT 6
        """, nativeQuery = true)
    List<RespondentAccountPartyProjection> findParty(@Param("accountId") Long accountId);
}
