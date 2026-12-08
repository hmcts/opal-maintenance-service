package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;

import java.util.List;
import java.util.Optional;

public interface RespondentAccountCaseInformationRepository
    extends JpaRepository<RespondentAccountEntity, Long> {

    // Each editor reads its values, ownership and version; the Respondent association supplies the logging Party ID.
    @Query(value = """
        SELECT a.respondent_account_id AS "respondentAccountId", a.business_unit_id AS "businessUnitId",
               a.version_number AS "versionNumber", CAST(a.casefile_type AS text) AS "casefileType",
               r.associated_account_id AS "respondentPartyId"
        FROM public.respondent_accounts a
        LEFT JOIN public.respondent_account_parties r
          ON r.respondent_account_id=a.respondent_account_id AND r.association_type='Respondent'
        WHERE a.respondent_account_id=:id
        """, nativeQuery = true)
    List<RespondentAccountCaseInformationProjection> findCaseType(@Param("id") Long accountId);

    @Query(value = """
        SELECT a.respondent_account_id AS "respondentAccountId",
               a.business_unit_id AS "businessUnitId",
               a.version_number AS "versionNumber",
               a.account_comment AS "accountComment",
               r.associated_account_id AS "respondentPartyId"
        FROM public.respondent_accounts a
        LEFT JOIN public.respondent_account_parties r
          ON r.respondent_account_id=a.respondent_account_id AND r.association_type='Respondent'
        WHERE a.respondent_account_id=:id
        """, nativeQuery = true)
    List<RespondentAccountCaseInformationProjection> findAccountComment(@Param("id") Long accountId);

    @Query(value = """
        SELECT a.respondent_account_id AS "respondentAccountId", a.business_unit_id AS "businessUnitId",
               a.version_number AS "versionNumber", a.remo_reference AS "remoReference",
               a.ca_reference AS "caReference", r.associated_account_id AS "respondentPartyId",
               ca.respondent_account_party_id AS "authorityAssociationId",
               ca.associated_account_id AS "centralAuthorityId", mc.name AS "centralAuthorityName"
        FROM public.respondent_accounts a
        LEFT JOIN public.respondent_account_parties r
          ON r.respondent_account_id=a.respondent_account_id AND r.association_type='Respondent'
        LEFT JOIN public.respondent_account_parties ca
          ON ca.respondent_account_id=a.respondent_account_id AND ca.association_type='Central Authority'
        LEFT JOIN public.major_creditors mc ON mc.major_creditor_id=ca.associated_account_id
        WHERE a.respondent_account_id=:id
        """, nativeQuery = true)
    List<RespondentAccountCaseInformationProjection> findAuthority(@Param("id") Long accountId);

    // Called after the failed updater transaction has rolled back; do not reload personal account details.
    @Transactional(readOnly = true)
    @Query("select a.versionNumber from RespondentAccountEntity a where a.respondentAccountId = :id")
    Optional<Long> findVersionNumber(@Param("id") Long accountId);
}
