package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.entity.NoteEntity;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.generated.model.NoteAddResponse;
import uk.gov.hmcts.opal.generated.model.NoteInput;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

/** Converts submitted note data to storage and saved note data to its JSON representation. */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public abstract class AccountNoteMapper {

    @Mapping(target = "noteId", ignore = true)
    @Mapping(target = "noteType", source = "input.noteType")
    @Mapping(target = "noteText", source = "input.noteText")
    @Mapping(target = "associatedRecordType", source = "associatedRecordType")
    @Mapping(target = "associatedRecordId", source = "associatedRecordId")
    @Mapping(target = "postedBy", source = "author.businessUnitUserId")
    @Mapping(target = "postedByName", source = "author.displayName")
    @Mapping(target = "postedDate", source = "postedAt")
    public abstract NoteEntity toEntity(NoteInput input, String associatedRecordType, String associatedRecordId,
                                        MaintenanceUser author, LocalDateTime postedAt);

    @Mapping(target = "recordType", source = "recordType")
    @Mapping(target = "recordId", source = "entity.associatedRecordId")
    public abstract NoteAddResponse toResponse(NoteEntity entity, NoteAccountType recordType);

    protected OffsetDateTime toUtc(LocalDateTime value) {
        return value == null ? null : value.atOffset(ZoneOffset.UTC);
    }
}
