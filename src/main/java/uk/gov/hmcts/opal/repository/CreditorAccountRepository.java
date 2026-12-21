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
