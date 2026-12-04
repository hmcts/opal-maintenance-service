package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.context.ApplicationEventPublisher;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceResponse;
import uk.gov.hmcts.opal.mapper.ApplicantAccountAtAGlanceMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountAtAGlanceDataSource;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.dto.ApplicantAccountAtAGlanceData;
import uk.gov.hmcts.opal.event.ApplicantAccountAtAGlancePersonalDataEvent;
import uk.gov.hmcts.opal.exception.ApplicantAccountError;
import uk.gov.hmcts.opal.exception.ApplicantAccountException;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.HashSet;

@Service
@RequiredArgsConstructor
public class ApplicantAccountAtAGlanceReader {
    private final ApplicantAccountAtAGlanceDataSource source;
    private final ApplicantAccountAtAGlanceMapper mapper;
    private final JsonMapper json;
    private final OpenApiSchemaValidator schemas;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VersionedResponse<ApplicantAccountAtAGlanceResponse> read(Long id, ApplicantAccountAccess.Viewer viewer) {
        var matches = source.findApplicants(id);
        if (matches.isEmpty()) {
            throw new EntityNotFoundException("Applicant account not found");
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Conflicting Applicant associations");
        }
        var row = matches.getFirst();
        validateIdentity(row, id);
        var account = row.applicant();
        if (account.getVersionNumber() == null || account.getVersionNumber() < 0) {
            throw new ApplicantAccountException(ApplicantAccountError.VERSION_UNAVAILABLE,
                "The Applicant account does not have a usable governing version");
        }
        ApplicantAccountAtAGlanceResponse response;
        try {
            response = mapper.toResponse(account, row.relationshipId(), row.respondentAccountId(),
                row.respondentAccountNumber(), row.respondent(), row.creditor(), row.payByBacs(),
                LocalDate.now(clock.withZone(ZoneOffset.UTC)));
            schemas.validate("ApplicantAccountAtAGlanceResponse", json.writeValueAsBytes(response));
        } catch (RuntimeException exception) {
            // Schema and parser diagnostics may include stored personal values. Discard the cause.
            throw new IllegalStateException("Invalid stored Applicant summary");
        }
        var individuals = new HashSet<Long>();
        individuals.add(row.respondent().getId());
        if (!Boolean.TRUE.equals(account.getParty().getOrganisation())) {
            individuals.add(account.getParty().getId());
        }
        events.publishEvent(new ApplicantAccountAtAGlancePersonalDataEvent(viewer.userId(), viewer.ipAddress(),
            clock.instant(), individuals));
        return new VersionedResponse<>(response, account.getVersionNumber());
    }

    private static void validateIdentity(ApplicantAccountAtAGlanceData row, Long requestedId) {
        if (row == null || row.applicant() == null || !requestedId.equals(row.applicant().getId())
            || !positive(row.relationshipId()) || !positive(row.respondentAccountId())
            || row.applicant().getParty() == null || !positive(row.applicant().getParty().getId())
            || row.respondent() == null || !positive(row.respondent().getId())
            || Boolean.TRUE.equals(row.respondent().getOrganisation())) {
            throw new IllegalStateException("Invalid stored Applicant summary identity");
        }
    }

    private static boolean positive(Long id) {
        return id != null && id > 0;
    }
}
