package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountPartyResponse;
import uk.gov.hmcts.opal.logging.ConsultationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountSummaryMapper;
import uk.gov.hmcts.opal.mapper.RespondentAccountHeaderMapper;
import uk.gov.hmcts.opal.mapper.RespondentAccountPartyMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountPartyRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountHeaderRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountSummaryRepository;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;
import uk.gov.hmcts.opal.validator.RespondentPartyValidator;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;

@Service
@RequiredArgsConstructor
public class RespondentAccountService {

    private final RespondentAccountSummaryRepository summaryRepository;
    private final RespondentAccountHeaderRepository headerRepository;
    private final RespondentAccountPartyRepository partyRepository;
    private final RespondentPartyValidator partyValidator;
    private final RespondentAccountPartyMapper partyMapper;
    private final MaintenanceUserService userService;
    private final RespondentAccountSummaryMapper mapper;
    private final RespondentAccountHeaderMapper headerMapper;
    private final RespondentAccountResponseValidator responseValidator;
    private final ConsultationLogger consultationLogger;
    private final Clock clock;

    @Transactional(readOnly = true)
    public VersionedResponse<RespondentAccountAtAGlanceResponse> getAtAGlance(Long respondentAccountId) {
        var respondentAccountSummaryRows = summaryRepository.findSummaries(respondentAccountId);
        if (respondentAccountSummaryRows.isEmpty()) {
            throw new EntityNotFoundException("Respondent account not found");
        }

        // Checking authorisation before the subsequent validations is required for
        // returned error precedence
        final var authorisedUser = userService.requireAuthorisedUser(
            respondentAccountSummaryRows.getFirst().getBusinessUnitId(),
            SEARCH_AND_VIEW_ACCOUNTS);

        if (respondentAccountSummaryRows.size() > 1) {
            throw new IllegalStateException("Respondent summary is ambiguous");
        }

        var summaryRow = respondentAccountSummaryRows.getFirst();
        if (summaryRow.getVersionNumber() == null) {
            throw new IllegalStateException("Respondent summary has no governing version");
        }

        var now = clock.instant();
        var response = mapper.toResponse(summaryRow, LocalDate.ofInstant(now, ZoneOffset.UTC));
        responseValidator.validate(response);

        consultationLogger.logConsultation(
            summaryRow.getRespondentPartyId(),
            response,
            authorisedUser,
            now);

        return new VersionedResponse<>(response, summaryRow.getVersionNumber());
    }

    @Transactional(readOnly = true)
    public VersionedResponse<RespondentAccountHeaderResponse> getHeaderSummary(Long respondentAccountId) {
        var respondentAccountHeaderRows = headerRepository.findHeaders(respondentAccountId);
        if (respondentAccountHeaderRows.isEmpty()) {
            throw new EntityNotFoundException("Respondent account not found");
        }

        // Keep permission denial ahead of errors in the stored Header, as for At-a-Glance.
        final var authorisedUser = userService.requireAuthorisedUser(
            respondentAccountHeaderRows.getFirst().getBusinessUnitId(),
            SEARCH_AND_VIEW_ACCOUNTS);

        if (respondentAccountHeaderRows.size() > 1) {
            throw new IllegalStateException("Respondent header is ambiguous");
        }

        var headerRow = respondentAccountHeaderRows.getFirst();
        if (headerRow.getVersionNumber() == null) {
            throw new IllegalStateException("Respondent header has no governing version");
        }

        var now = clock.instant();
        var response = headerMapper.toResponse(headerRow);
        responseValidator.validate(response);

        consultationLogger.logConsultation(response, authorisedUser, now);

        return new VersionedResponse<>(response, headerRow.getVersionNumber());
    }

    @Transactional(readOnly = true)
    public VersionedResponse<RespondentAccountPartyResponse> getParty(Long respondentAccountId) {
        var partyRows = partyRepository.findParty(respondentAccountId);
        if (partyRows.isEmpty()) {
            throw new EntityNotFoundException("Respondent account not found");
        }

        // As for the summaries, permission denial takes precedence over invalid stored data.
        var partyRow = partyRows.getFirst();
        final var authorisedUser = userService.requireAuthorisedUser(
            partyRow.getBusinessUnitId(),
            SEARCH_AND_VIEW_ACCOUNTS);

        if (partyRow.getRespondentAccountPartyId() == null) {
            throw new EntityNotFoundException("Respondent account party not found");
        }

        var now = clock.instant();
        var today = LocalDate.ofInstant(now, ZoneOffset.UTC);

        // Check source-only invariants; required fields and value constraints belong to the response schema.
        partyValidator.validate(partyRows, today);
        var response = partyMapper.toResponse(partyRows, today);
        responseValidator.validate(response);

        // The response supplies the Party ID; employer and third-party source keys remain internal.
        consultationLogger.logConsultation(
            partyRow.getJoinedDebtorDetailId(), partyRow.getJoinedThirdPartyContactId(),
            response, authorisedUser, now);

        return new VersionedResponse<>(response, partyRow.getVersionNumber());
    }

}
