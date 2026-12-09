package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;

import java.util.List;

public interface MinorCreditorAccountHeaderRepository extends Repository<CreditorAccountEntity, Long> {

    // The view owns MN eligibility and payment aggregation; two rows are enough to detect ambiguity.
    @Query(value = """
        SELECT h.creditor_account_id AS "creditorAccountId",
               h.party_id AS "partyId",
               h.version_number AS "versionNumber",
               h.business_unit_id AS "businessUnitId",
               h.business_unit_code AS "businessUnitCode",
               h.business_unit_name AS "businessUnitName",
               h.account_number AS "accountNumber",
               h.organisation AS "organisation",
               h.title AS "title",
               h.forenames AS "forenames",
               h.surname AS "surname",
               h.organisation_name AS "organisationName",
               h.hold_payout AS "paymentHold",
               h.awaiting_payout AS "awaitingPayout"
          FROM public.v_minor_creditor_account_header h
         WHERE h.creditor_account_id = :accountId
         LIMIT 2
        """, nativeQuery = true)
    List<MinorCreditorAccountHeaderProjection> findHeaders(@Param("accountId") Long accountId);
}
