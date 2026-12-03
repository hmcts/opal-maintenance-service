package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.ApplicantRelationshipEntity;

import java.util.List;

public interface ApplicantRelationshipRepository extends JpaRepository<ApplicantRelationshipEntity, Long> {

    default List<ApplicantRelationshipEntity> findApplicants(Long applicantId) {
        // Two matches suffice to reject ambiguity without materialising an unbounded result.
        return findApplicantMatches(applicantId, Limit.of(2));
    }

    @Query("""
        select relationship from ApplicantRelationshipEntity relationship
        where relationship.associatedAccountId = :applicantId and relationship.associationType = 'Applicant'
        """)
    List<ApplicantRelationshipEntity> findApplicantMatches(@Param("applicantId") Long applicantId,
                                                          Limit limit);
}
