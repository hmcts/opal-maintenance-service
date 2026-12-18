package uk.gov.hmcts.opal.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.DebtorDetailEntity;

import java.util.Optional;

public interface DebtorDetailRepository extends JpaRepository<DebtorDetailEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from DebtorDetailEntity e where e.debtorDetailId = :id")
    Optional<DebtorDetailEntity> findLockedByDebtorDetailId(@Param("id") Long id);
}
