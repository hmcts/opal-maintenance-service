package uk.gov.hmcts.opal.repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.PartyEntity;

import java.util.Optional;

public interface PartyRepository extends JpaRepository<PartyEntity, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select e from PartyEntity e where e.partyId = :id")
    Optional<PartyEntity> findLockedByPartyId(@Param("id") Long id);
}
