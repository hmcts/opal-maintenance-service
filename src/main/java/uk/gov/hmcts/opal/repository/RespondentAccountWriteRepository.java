package uk.gov.hmcts.opal.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.RespondentAccountEntity;
import uk.gov.hmcts.opal.repository.extensions.RespondentAccountWriteOperations;

import java.util.List;
import java.util.Optional;

public interface RespondentAccountWriteRepository
    extends JpaRepository<RespondentAccountEntity, Long>, RespondentAccountWriteOperations {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select a from RespondentAccountEntity a where a.respondentAccountId = :id")
    Optional<RespondentAccountEntity> findLockedById(@Param("id") Long accountId);

    @Query(value = """
        SELECT respondent_account_party_id AS "respondentAccountPartyId", associated_account_id AS "partyId"
        FROM public.respondent_account_parties WHERE respondent_account_id=:id AND association_type='Respondent'
        ORDER BY respondent_account_party_id
        """, nativeQuery = true)
    List<RespondentAccountAssociationProjection> findRespondentAssociations(@Param("id") Long accountId);

    @Query(value = """
        SELECT EXISTS(SELECT 1 FROM public.respondent_account_parties
                      WHERE respondent_account_id<>:accountId AND associated_account_id=:partyId
                        AND association_type='Respondent')
            OR EXISTS(SELECT 1 FROM public.creditor_accounts WHERE minor_creditor_party_id=:partyId)
        """, nativeQuery = true)
    boolean hasOtherPartyReferences(@Param("accountId") Long accountId, @Param("partyId") Long partyId);

    @Query(value = """
        SELECT EXISTS(SELECT 1 FROM public.respondent_accounts
                      WHERE respondent_account_id<>:accountId AND debtor_detail_id=:debtorId)
        """, nativeQuery = true)
    boolean hasOtherDebtorReferences(@Param("accountId") Long accountId, @Param("debtorId") Long debtorDetailId);

    @Query(value = """
        SELECT EXISTS(SELECT 1 FROM public.respondent_accounts
                      WHERE respondent_account_id<>:accountId AND third_party_contact_id=:contactId)
            OR EXISTS(SELECT 1 FROM public.creditor_accounts WHERE third_party_contact_id=:contactId)
        """, nativeQuery = true)
    boolean hasOtherThirdPartyReferences(@Param("accountId") Long accountId,
                                         @Param("contactId") Long thirdPartyContactId);
}
