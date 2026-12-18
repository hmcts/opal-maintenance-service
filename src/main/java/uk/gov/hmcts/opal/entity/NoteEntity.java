package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnTransformer;

import java.time.LocalDateTime;

/** Existing note storage; the account-notes API only creates rows and never edits saved notes. */
@Entity
@Table(name = "notes", schema = "public")
@Getter
@Setter
@NoArgsConstructor
public class NoteEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "note_generator")
    @SequenceGenerator(name = "note_generator", sequenceName = "public.note_id_seq", allocationSize = 1)
    @Column(name = "note_id", nullable = false)
    private Long noteId;

    @Column(name = "note_type", nullable = false, columnDefinition = "public.t_note_type_enum")
    @ColumnTransformer(write = "?::public.t_note_type_enum")
    private String noteType;

    @Column(name = "associated_record_type", nullable = false,
        columnDefinition = "public.t_associated_record_type_enum")
    @ColumnTransformer(write = "?::public.t_associated_record_type_enum")
    private String associatedRecordType;

    @Column(name = "associated_record_id", nullable = false, length = 30)
    private String associatedRecordId;

    @Column(name = "note_text", nullable = false, columnDefinition = "text")
    private String noteText;

    @Column(name = "posted_date", nullable = false)
    private LocalDateTime postedDate;

    @Column(name = "posted_by", length = 20)
    private String postedBy;

    @Column(name = "posted_by_name", length = 100)
    private String postedByName;
}
