package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.authorisation.MinorCreditorBankDetailsAccess;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountDetailsResponse;
import uk.gov.hmcts.opal.logging.ConsultationLogger;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountAtAGlanceMapper;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountHeaderMapper;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountDetailsMapper;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountAtAGlanceRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountAtAGlanceProjection;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountHeaderRepository;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsRepository;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountResponseValidator;

import java.time.Clock;
import java.util.List;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;

@Service
@RequiredArgsConstructor
public class MinorCreditorAccountService {

    private final MinorCreditorAccountHeaderRepository repository;
    private final MaintenanceUserService userService;
    private final MinorCreditorAccountHeaderMapper mapper;
    private final MinorCreditorAccountResponseValidator responseValidator;
    private final ConsultationLogger consultationLogger;
    private final Clock clock;
    private final MinorCreditorAccountAtAGlanceRepository summaryRepository;
    private final MinorCreditorAccountAtAGlanceMapper summaryMapper;
    private final MinorCreditorAccountDetailsRepository detailsRepository;
    private final MinorCreditorAccountDetailsMapper detailsMapper;
    private final MinorCreditorAccountBankDetailsReader bankDetailsReader;
    private final MinorCreditorBankDetailsAccess bankDetailsAccess;

    @Transactional(readOnly = true)
    public VersionedResponse<MinorCreditorAccountDetailsResponse> getDetails(Long creditorAccountId) {
        // Load the account and its existing Party/address using one unique-key query.
        var row = detailsRepository.findDetails(creditorAccountId)
            .orElseThrow(() -> new EntityNotFoundException("Minor Creditor account not found"));

        // Account reading and nested banking are separate permissions in this account's stored owning BU.
        var user = userService.requireAuthorisedUser(row.getBusinessUnitId(), SEARCH_AND_VIEW_ACCOUNTS);
        var banking = bankDetailsReader.read(row, bankDetailsAccess.canView(row.getBusinessUnitId()));

        // Map the prepared data to JSON DTOs, then let the response schema enforce required output.
        var response = detailsMapper.toResponse(row, banking);
        responseValidator.validate(response);

        // The existing listener sends the selected Consultation after commit and successful HTTP completion.
        consultationLogger.logConsultation(response, user, clock.instant());
        return new VersionedResponse<>(response, row.getVersionNumber());
    }

    @Transactional(readOnly = true)
    public VersionedResponse<MinorCreditorAccountHeaderResponse> getHeaderSummary(Long creditorAccountId) {
        var rows = repository.findHeaders(creditorAccountId);
        if (rows.isEmpty()) {
            throw new EntityNotFoundException("Minor Creditor account not found");
        }

        // As for Respondent reads, permission denial precedes diagnostics about the stored Header.
        var row = rows.getFirst();
        final var user = userService.requireAuthorisedUser(row.getBusinessUnitId(), SEARCH_AND_VIEW_ACCOUNTS);

        if (rows.size() > 1) {
            throw new IllegalStateException("Minor Creditor header is ambiguous");
        }

        if (row.getVersionNumber() == null) {
            throw new IllegalStateException("Minor Creditor header has no governing version");
        }

        var now = clock.instant();
        var response = mapper.toResponse(row);
        responseValidator.validate(response);

        // Select the individual from the returned representation; Applicant links do not add another log.
        consultationLogger.logConsultation(response, user, now);

        return new VersionedResponse<>(response, row.getVersionNumber());
    }

    @Transactional(readOnly = true)
    public VersionedResponse<MinorCreditorAccountAtAGlanceResponse> getAtAGlance(Long creditorAccountId) {
        var rows = summaryRepository.findSummaries(creditorAccountId);
        if (rows.isEmpty()) {
            throw new EntityNotFoundException("Minor Creditor account not found");
        }

        // Every summary belongs to this creditor; check its stored owner before exposing data-quality diagnostics.
        final var user = userService.requireAuthorisedUser(
            rows.getFirst().getBusinessUnitId(), SEARCH_AND_VIEW_ACCOUNTS);
        var row = singleSummary(rows);

        var now = clock.instant();
        var response = summaryMapper.toResponse(row);
        responseValidator.validate(response);
        consultationLogger.logConsultation(row.getRespondentPartyId(), response, user, now);

        return new VersionedResponse<>(response, row.getVersionNumber());
    }

    private static MinorCreditorAccountAtAGlanceProjection singleSummary(
        List<MinorCreditorAccountAtAGlanceProjection> rows
    ) {
        try {
            return DataAccessUtils.requiredSingleResult(rows);
        } catch (IncorrectResultSizeDataAccessException exception) {
            // Translate only cardinality failure into the service's existing safe stored-data error response.
            throw new IllegalStateException("Minor Creditor summary is ambiguous");
        }
    }
}
