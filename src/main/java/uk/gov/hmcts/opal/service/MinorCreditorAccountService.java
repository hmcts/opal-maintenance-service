package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.MaintenanceUserService;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountHeaderResponse;
import uk.gov.hmcts.opal.logging.ConsultationLogger;
import uk.gov.hmcts.opal.mapper.MinorCreditorAccountHeaderMapper;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountHeaderRepository;
import uk.gov.hmcts.opal.validator.MinorCreditorAccountResponseValidator;

import java.time.Clock;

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
}
