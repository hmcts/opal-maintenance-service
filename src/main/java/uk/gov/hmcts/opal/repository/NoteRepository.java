package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import uk.gov.hmcts.opal.entity.NoteEntity;

public interface NoteRepository extends JpaRepository<NoteEntity, Long> {
}
