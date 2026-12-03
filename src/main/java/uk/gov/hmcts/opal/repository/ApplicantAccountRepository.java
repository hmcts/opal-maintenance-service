package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;

public interface ApplicantAccountRepository extends JpaRepository<ApplicantCreditorEntity, Long> { }
