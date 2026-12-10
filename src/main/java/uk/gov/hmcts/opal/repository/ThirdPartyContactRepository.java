package uk.gov.hmcts.opal.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.ThirdPartyContactEntity;

import java.util.Optional;

public interface ThirdPartyContactRepository extends JpaRepository<ThirdPartyContactEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from ThirdPartyContactEntity e where e.thirdPartyContactId = :id")
    Optional<ThirdPartyContactEntity> findLockedByThirdPartyContactId(@Param("id") Long id);
}
