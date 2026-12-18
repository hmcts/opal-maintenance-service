package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;
import uk.gov.hmcts.opal.repository.extensions.CreditorAccountWriteOperations;

import java.util.Optional;

public interface CreditorAccountRepository
    extends JpaRepository<CreditorAccountEntity, Long>, CreditorAccountWriteOperations {

    @Query("""
        select a.creditorAccountId as accountId, a.businessUnitId as businessUnitId,
               a.versionNumber as versionNumber
        from CreditorAccountEntity a where a.creditorAccountId = :id and a.creditorAccountType = 'MN'
        """)
    Optional<AccountNoteTargetProjection> findMinorCreditorNoteTargetById(@Param("id") Long accountId);

    // EXISTS verifies the Applicant role without multiplying the receiving account when links are repeated.
    @Query(value = """
        SELECT a.creditor_account_id AS "accountId", a.business_unit_id AS "businessUnitId",
               a.version_number AS "versionNumber"
        FROM public.creditor_accounts a WHERE a.creditor_account_id=:id
          AND EXISTS(SELECT 1 FROM public.respondent_account_parties r
                     WHERE r.association_type='Applicant' AND r.associated_account_id=a.creditor_account_id)
        """, nativeQuery = true)
    Optional<AccountNoteTargetProjection> findApplicantNoteTargetById(@Param("id") Long accountId);

    @Query("""
        select a from CreditorAccountEntity a left join fetch a.minorCreditorParty
        where a.creditorAccountId = :id and a.creditorAccountType = 'MN'
        """)
    Optional<CreditorAccountEntity> findMinorCreditorById(@Param("id") Long id);

    // Applicant associations point to creditor accounts, rather than directly to their Parties.
    @Query(value = """
        SELECT EXISTS(SELECT 1 FROM public.respondent_account_parties
        WHERE association_type='Applicant' AND associated_account_id=:id)
        """, nativeQuery = true)
    boolean hasApplicantAssociation(@Param("id") Long accountId);

    // A failed transaction may need version-only conflict classification without reloading personal details.
    @Transactional(readOnly = true)
    @Query("select a.versionNumber from CreditorAccountEntity a where a.creditorAccountId = :id")
    Optional<Long> findVersionNumber(@Param("id") Long id);
}
