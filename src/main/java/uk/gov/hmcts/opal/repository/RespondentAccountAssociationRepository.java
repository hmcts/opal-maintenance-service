package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.RespondentAccountAssociationEntity;

import java.util.List;

public interface RespondentAccountAssociationRepository
    extends JpaRepository<RespondentAccountAssociationEntity, Long> {
    @Query("""
        select a from RespondentAccountAssociationEntity a
        where a.respondentAccountId = :id and a.associationType = 'Central Authority'
        """)
    List<RespondentAccountAssociationEntity> findCentralAuthorities(@Param("id") Long accountId);
}
