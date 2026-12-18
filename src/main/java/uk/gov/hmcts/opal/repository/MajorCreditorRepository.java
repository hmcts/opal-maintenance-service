package uk.gov.hmcts.opal.repository;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.opal.entity.MajorCreditorEntity;

@Repository
public interface MajorCreditorRepository extends JpaRepository<MajorCreditorEntity, Long> {

    Optional<MajorCreditorEntity> findByBusinessUnitIdAndMajorCreditorCode(Short businessUnitId, String code);

    @Query("""
        SELECT majorCreditor
        FROM MajorCreditorEntity majorCreditor
        LEFT JOIN FETCH majorCreditor.country
        WHERE majorCreditor.businessUnitId = :businessUnitId
          AND (:centralAuthority IS NULL OR majorCreditor.centralAuthority = :centralAuthority)
          AND (:active IS NULL OR majorCreditor.active = :active)
        ORDER BY majorCreditor.name ASC, majorCreditor.majorCreditorId ASC
        """)
    List<MajorCreditorEntity> findMajorCreditors(
        @Param("businessUnitId") Short businessUnitId,
        @Param("centralAuthority") @Nullable Boolean centralAuthority,
        @Param("active") @Nullable Boolean active
    );

    @Query(value = """
        SELECT account.major_creditor_id AS "majorCreditorId",
               account.creditor_account_id AS "creditorAccountId"
        FROM public.creditor_accounts account
        JOIN public.major_creditors reference ON reference.major_creditor_id = account.major_creditor_id
            AND reference.business_unit_id = account.business_unit_id
        WHERE account.business_unit_id = :businessUnitId
          AND account.creditor_account_type = 'MJ'
          AND account.major_creditor_id IN (:referenceIds)
        """, nativeQuery = true)
    List<AccountLink> findLinkedAccounts(
        @Param("businessUnitId") Short businessUnitId,
        @Param("referenceIds") List<Long> referenceIds
    );

    interface AccountLink {
        Long getMajorCreditorId();

        Long getCreditorAccountId();
    }
}
