package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.logging.ConsultationLogger;
import uk.gov.hmcts.opal.mapper.RespondentAccountSummaryMapper;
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
    private final MaintenanceUserService userService;
    private final RespondentAccountSummaryMapper mapper;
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
              SEARCH_AND_VIEW_ACCOUNTS
        );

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
              now
        );

        return new VersionedResponse<>(response, summaryRow.getVersionNumber());
    }
}
