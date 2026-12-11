package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.ServletWebRequest;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;
import uk.gov.hmcts.opal.logging.ConsultationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountSummaryMapper;
import uk.gov.hmcts.opal.mapper.RespondentAccountHeaderMapper;
import uk.gov.hmcts.opal.repository.RespondentAccountHeaderRepository;
import uk.gov.hmcts.opal.repository.RespondentAccountSummaryRepository;
import uk.gov.hmcts.opal.validator.RespondentAccountResponseValidator;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;

@Service
@RequiredArgsConstructor
public class RespondentAccountService {

    private final RespondentAccountSummaryRepository repository;
    private final RespondentAccountHeaderRepository headerRepository;
    private final MaintenanceUserService userService;
    private final RespondentAccountSummaryMapper mapper;
    private final RespondentAccountHeaderMapper headerMapper;
    private final RespondentAccountResponseValidator responseValidator;
    private final ConsultationLogger consultationLogger;
    private final Clock clock;

    @Transactional(readOnly = true)
    public VersionedResponse<RespondentAccountAtAGlanceResponse> getAtAGlance(Long respondentAccountId) {
        var respondentAccountSummaryRows = repository.findSummaries(respondentAccountId);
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

        // HEAD and matching conditional GETs return no personal-data body to record as viewed.
        if (returnsHeaderBody(headerRow.getVersionNumber())) {
            consultationLogger.logConsultation(response, authorisedUser, now);
        }

        return new VersionedResponse<>(response, headerRow.getVersionNumber());
    }

    private static boolean returnsHeaderBody(long version) {
        // Evaluate MVC's body decision before commit; the request-only wrapper does not change the HTTP response.
        return LogUtil.getCurrentRequest()
            .map(request -> !"HEAD".equals(request.getMethod())
                && !new ServletWebRequest(request).checkNotModified("\"" + version + "\""))
            .orElse(true);
    }

}
