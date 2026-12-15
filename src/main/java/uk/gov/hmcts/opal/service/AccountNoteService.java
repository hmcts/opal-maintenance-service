package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.event.AccountNoteCreatedEvent;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.generated.model.NoteAddRequest;
import uk.gov.hmcts.opal.generated.model.NoteAddResponse;
import uk.gov.hmcts.opal.generated.model.NoteInput;
import uk.gov.hmcts.opal.logging.PersonalDataIpAddress;
import uk.gov.hmcts.opal.mapper.AccountNoteMapper;
import uk.gov.hmcts.opal.repository.AccountNoteTargetProjection;
import uk.gov.hmcts.opal.repository.CreditorAccountRepository;
import uk.gov.hmcts.opal.repository.NoteRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountWriteRepository;
import uk.gov.hmcts.opal.validator.AccountNoteResponseValidator;
import uk.gov.hmcts.opal.validator.IfMatchValidator;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.Optional;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.RM_ADD_ACCOUNT_NOTES;
import static uk.gov.hmcts.opal.exception.RequestValidationError.INVALID_REQUEST;

/** Owns one immutable note creation and its receiving account's version transaction. */
@Service
@RequiredArgsConstructor
public class AccountNoteService {

    private final RespondentAccountWriteRepository respondents;
    private final CreditorAccountRepository creditors;
    private final NoteRepository notes;
    private final MaintenanceUserService users;
    private final IfMatchValidator versions;
    private final AccountNoteMapper mapper;
    private final AccountNoteResponseValidator responses;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Transactional
    public NoteAddResponse addNote(Short businessUnitId, String ifMatch, NoteAddRequest request) {
        var submitted = requiredInput(request);

        // 1. Resolve the stored owner, authorise note creation there and reject a stale account version.
        var target = loadTarget(submitted.getRecordType(), parseAccountId(submitted.getRecordId()));
        if (!Objects.equals(businessUnitId, target.getBusinessUnitId())) {
            throw new AccessDeniedException("Note Business Unit does not match the receiving account");
        }
        var author = users.requireAuthorisedUser(target.getBusinessUnitId(), RM_ADD_ACCOUNT_NOTES);
        long expectedVersion = versions.checkAgainstCurrentVersion(ifMatch, target.getVersionNumber());
        validatePostingMetadata(author, expectedVersion);

        // 2. Insert the exact submitted text with the authenticated author and one server UTC timestamp.
        var occurredAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var postedAt = LocalDateTime.ofInstant(occurredAt, ZoneOffset.UTC);
        String physicalType = submitted.getRecordType() == NoteAccountType.RESPONDENT_ACCOUNT
            ? "respondent_accounts" : "creditor_accounts";
        var saved = notes.saveAndFlush(mapper.toEntity(submitted, physicalType,
            target.getAccountId().toString(), author, postedAt));

        // 3. Advance this root once. A competing writer makes the entire note insert roll back.
        advanceVersion(submitted.getRecordType(), target.getAccountId(), expectedVersion);

        // 4. Prepare the saved representation and metadata; Collection is submitted only after commit.
        var response = mapper.toResponse(saved, submitted.getRecordType());
        responses.validate(response);
        events.publishEvent(new AccountNoteCreatedEvent(target.getAccountId(), saved.getAssociatedRecordType(),
            author.userId(), PersonalDataIpAddress.normalize(author.ipAddress()), occurredAt,
            LogUtil.getOrCreateOpalOperationId()));
        return response;
    }

    private AccountNoteTargetProjection loadTarget(NoteAccountType type, Long id) {
        Optional<AccountNoteTargetProjection> target = switch (type) {
            case RESPONDENT_ACCOUNT -> respondents.findNoteTargetById(id);
            case APPLICANT_ACCOUNT -> creditors.findApplicantNoteTargetById(id);
            case MINOR_CREDITOR_ACCOUNT -> creditors.findMinorCreditorNoteTargetById(id);
        };
        return target.orElseThrow(() -> new EntityNotFoundException("Receiving note account not found"));
    }

    private void advanceVersion(NoteAccountType type, Long id, long expectedVersion) {
        if (type == NoteAccountType.RESPONDENT_ACCOUNT) {
            respondents.advanceVersionIfCurrent(id, expectedVersion);
        } else {
            // Applicant and Minor Creditor are two logical routes to the same physical creditor root.
            creditors.advanceVersionIfCurrent(id, expectedVersion);
        }
    }

    private static NoteInput requiredInput(NoteAddRequest request) {
        if (request == null || request.getNote() == null || request.getNote().getRecordType() == null) {
            throw invalidRequest();
        }
        return request.getNote();
    }

    private static Long parseAccountId(String value) {
        if (value == null || !value.matches("[1-9][0-9]{0,18}")) {
            throw invalidRequest();
        }
        try {
            return Long.parseLong(value);
        } catch (NumberFormatException exception) {
            // Parser messages include the submitted value; do not keep them as a cause or diagnostic.
            throw invalidRequest();
        }
    }

    private static void validatePostingMetadata(MaintenanceUser author, long version) {
        if (version == Long.MAX_VALUE || author == null || author.userId() == null || author.userId() <= 0
            || !fitsPostingColumn(author.businessUnitUserId(), 20) || !fitsPostingColumn(author.displayName(), 100)) {
            throw new IllegalStateException("Invalid account note posting metadata");
        }
    }

    private static boolean fitsPostingColumn(String value, int limit) {
        return value != null && !value.isBlank() && value.indexOf('\u0000') < 0
            && value.codePointCount(0, value.length()) <= limit;
    }

    private static OpalApiException invalidRequest() {
        return new OpalApiException(INVALID_REQUEST, "Invalid account note request");
    }
}
