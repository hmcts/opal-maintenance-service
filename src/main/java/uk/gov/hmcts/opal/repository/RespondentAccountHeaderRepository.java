package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;

import java.util.List;

public interface RespondentAccountHeaderRepository extends Repository<RespondentAccountEntity, Long> {

    // Keep the account when its required association is missing, and bound ambiguity detection to two rows.
    @Query(value = """
        SELECT h.respondent_account_id AS "respondentAccountId",
               r.respondent_account_party_id AS "respondentAccountPartyId",
               r.associated_account_id AS "partyId",
               h.version_number AS "versionNumber",
               h.business_unit_id AS "businessUnitId",
               h.business_unit_code AS "businessUnitCode",
               h.business_unit_name AS "businessUnitName",
               h.account_number AS "accountNumber",
               CAST(h.casefile_type AS text) AS "casefileType",
               CAST(h.account_status AS text) AS "accountStatus",
               h.respondent_title AS "respondentTitle",
               h.respondent_forenames AS "respondentForenames",
               h.respondent_surname AS "respondentSurname",
               h.account_balance AS "accountBalance",
               h.total_arrears AS "totalArrears",
               h.date_arrears_last_updated AS "dateArrearsLastUpdated"
          FROM public.v_respondent_accounts_header h
          LEFT JOIN public.respondent_account_parties r
            ON r.respondent_account_id = h.respondent_account_id
           AND r.association_type = 'Respondent'
         WHERE h.respondent_account_id = :accountId
         LIMIT 2
        """, nativeQuery = true)
    List<RespondentAccountHeaderProjection> findHeaders(@Param("accountId") Long accountId);
}
