package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.opal.entity.ApplicantAliasEntity;

import java.util.List;

public interface ApplicantAliasRepository extends JpaRepository<ApplicantAliasEntity, Long> {
    List<ApplicantAliasEntity> findByPartyIdOrderBySequenceNumberAscIdAsc(Long partyId);
}
