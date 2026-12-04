package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.ApplicantAccountError;
import uk.gov.hmcts.opal.exception.ApplicantAccountException;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderSummaryResponse;
import uk.gov.hmcts.opal.mapper.ApplicantAccountHeaderMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountHeaderDataSource;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

@Service
@RequiredArgsConstructor
public class ApplicantAccountHeaderReader {
    private final ApplicantAccountHeaderDataSource source;
    private final ApplicantAccountHeaderMapper mapper;
    private final JsonMapper json;
    private final OpenApiSchemaValidator schemas;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VersionedResponse<ApplicantAccountHeaderSummaryResponse> read(Long id) {
        var matches = source.findApplicants(id);
        if (matches == null) {
            throw new IllegalStateException("Invalid stored Applicant header identity");
        }
        if (matches.isEmpty()) {
            throw new EntityNotFoundException("Applicant account not found");
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Conflicting Applicant associations");
        }
        var row = matches.getFirst();
        validateIdentity(row, id);
        if (row.version() == null || row.version() < 0) {
            throw new ApplicantAccountException(ApplicantAccountError.VERSION_UNAVAILABLE,
                "The Applicant account does not have a usable governing version");
        }
        ApplicantAccountHeaderSummaryResponse response;
        try {
            response = mapper.toResponse(row);
            schemas.validate("ApplicantAccountHeaderSummaryResponse", json.writeValueAsBytes(response));
        } catch (RuntimeException exception) {
            // Mapping/schema diagnostics may contain stored personal values. Never propagate them.
            throw new IllegalStateException("Invalid stored Applicant header");
        }
        return new VersionedResponse<>(response, row.version());
    }

    private static void validateIdentity(ApplicantAccountHeaderData row, Long id) {
        if (row == null || !id.equals(row.applicantAccountId()) || !positive(row.respondentAccountId())
            || !positive(row.relationshipId()) || !positive(row.partyId())
            || row.businessUnitId() == null || row.businessUnitId() <= 0) {
            throw new IllegalStateException("Invalid stored Applicant header identity");
        }
    }

    private static boolean positive(Long id) {
        return id != null && id > 0;
    }
}
