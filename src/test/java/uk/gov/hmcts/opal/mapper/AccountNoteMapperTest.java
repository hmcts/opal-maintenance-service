package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.Test;
import org.mapstruct.factory.Mappers;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.entity.NoteEntity;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.generated.model.NoteInput;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;

class AccountNoteMapperTest {

    private final AccountNoteMapper mapper = Mappers.getMapper(AccountNoteMapper.class);

    @Test
    void constructsAnUnidentifiedNoteWithAuthenticatedPostingMetadata() {
        var input = new NoteInput().recordType(NoteAccountType.APPLICANT_ACCOUNT).recordId("958101")
            .noteType(NoteInput.NoteTypeEnum.NT).noteText("  Please telephone.\n");
        var author = new MaintenanceUser(123L, "BUU-1", "David Morgan", "192.0.2.1");
        var time = LocalDateTime.of(2026, 12, 15, 10, 30, 0, 123456000);

        var saved = mapper.toEntity(input, "creditor_accounts", "958101", author, time);

        assertThat(saved.getNoteId()).isNull();
        assertThat(saved.getNoteType()).isEqualTo("NT");
        assertThat(saved.getAssociatedRecordType()).isEqualTo("creditor_accounts");
        assertThat(saved.getAssociatedRecordId()).isEqualTo("958101");
        assertThat(saved.getNoteText()).isEqualTo("  Please telephone.\n");
        assertThat(saved.getPostedBy()).isEqualTo("BUU-1");
        assertThat(saved.getPostedByName()).isEqualTo("David Morgan");
        assertThat(saved.getPostedDate()).isEqualTo(time);
    }

    @Test
    void mapsSavedIdentityTimeAndOriginalTextWithoutLosingBigintPrecision() {
        var time = LocalDateTime.of(2026, 12, 15, 10, 30, 0, 123456000);
        var entity = new NoteEntity();
        entity.setNoteId(9007199254760001L);
        entity.setAssociatedRecordId("9007199254760003");
        entity.setAssociatedRecordType("creditor_accounts");
        entity.setNoteType("NT");
        entity.setNoteText("\tPlease telephone.\n");
        entity.setPostedBy("BUU-1");
        entity.setPostedByName("David Morgan");
        entity.setPostedDate(time);

        var response = mapper.toResponse(entity, NoteAccountType.MINOR_CREDITOR_ACCOUNT);

        assertThat(response.getNoteId()).isEqualTo("9007199254760001");
        assertThat(response.getRecordId()).isEqualTo("9007199254760003");
        assertThat(response.getRecordType()).isEqualTo(NoteAccountType.MINOR_CREDITOR_ACCOUNT);
        assertThat(response.getNoteType().getValue()).isEqualTo("NT");
        assertThat(response.getNoteText()).isEqualTo("\tPlease telephone.\n");
        assertThat(response.getPostedBy()).isEqualTo("BUU-1");
        assertThat(response.getPostedByName()).isEqualTo("David Morgan");
        assertThat(response.getPostedDate()).isEqualTo(time.atOffset(ZoneOffset.UTC));
    }
}
