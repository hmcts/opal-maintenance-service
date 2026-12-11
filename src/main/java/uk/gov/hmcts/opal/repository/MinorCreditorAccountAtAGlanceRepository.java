package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;

import java.util.List;

public interface MinorCreditorAccountAtAGlanceRepository extends Repository<CreditorAccountEntity, Long> {

    // Repeated orders for the same Respondent collapse; two distinct summaries are enough to detect ambiguity.
    @Query(value = """
        SELECT DISTINCT s.creditor_account_id AS "creditorAccountId",
               s.business_unit_id AS "businessUnitId",
               s.version_number AS "versionNumber",
               s.party_id AS "partyId",
               s.organisation AS "organisation",
               s.title AS "title",
               s.forenames AS "forenames",
               s.surname AS "surname",
               s.organisation_name AS "organisationName",
               s.address_line_1 AS "addressLine1",
               s.address_line_2 AS "addressLine2",
               s.address_line_3 AS "addressLine3",
               s.address_line_4 AS "addressLine4",
               s.address_line_5 AS "addressLine5",
               s.postcode AS "postcode",
               s.country_id AS "countryId",
               s.country_name AS "countryName",
               s.pay_by_bacs AS "payByBacs",
               s.respondent_account_id AS "respondentAccountId",
               s.respondent_account_number AS "respondentAccountNumber",
               s.respondent_party_id AS "respondentPartyId",
               s.respondent_title AS "respondentTitle",
               s.respondent_forenames AS "respondentForenames",
               s.respondent_surname AS "respondentSurname",
               s.respondent_restrict_personal_information AS "respondentRestrictPersonalInformation"
          FROM public.v_minor_creditor_accounts_summary s
         WHERE s.creditor_account_id = :accountId
         LIMIT 2
        """, nativeQuery = true)
    List<MinorCreditorAccountAtAGlanceProjection> findSummaries(@Param("accountId") Long accountId);
}
