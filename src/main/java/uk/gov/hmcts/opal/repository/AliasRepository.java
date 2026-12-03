package uk.gov.hmcts.opal.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.AliasEntity;

import java.util.List;

public interface AliasRepository extends JpaRepository<AliasEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from AliasEntity e where e.partyId = :id order by e.aliasId")
    List<AliasEntity> findLockedByPartyId(@Param("id") Long id);
}
