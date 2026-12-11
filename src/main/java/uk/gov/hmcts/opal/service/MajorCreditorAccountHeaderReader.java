package uk.gov.hmcts.opal.service;

import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.generated.model.MajorCreditorAccountHeaderSummaryResponse;
import uk.gov.hmcts.opal.mapper.MajorCreditorAccountHeaderMapper;
import uk.gov.hmcts.opal.repository.MajorCreditorAccountHeaderRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

@Service
@RequiredArgsConstructor
public class MajorCreditorAccountHeaderReader {
    private final MajorCreditorAccountHeaderRepository repository;
    private final MajorCreditorAccountHeaderMapper mapper;
    private final JsonMapper json;
    private final OpenApiSchemaValidator schemas;

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public VersionedResponse<MajorCreditorAccountHeaderSummaryResponse> read(Long id) {
        var rows = repository.findHeaders(id);
        if (rows != null && rows.isEmpty()) {
            throw new EntityNotFoundException("Major creditor account not found");
        }
        if (rows == null || rows.size() != 1) {
            throw invalidStoredHeader();
        }
        var row = rows.getFirst();
        if (row == null || !id.equals(row.creditorAccountId()) || row.majorCreditorId() == null
            || row.majorCreditorId() <= 0 || row.businessUnitId() == null || row.businessUnitId() <= 0
            || row.version() == null || row.version() < 0) {
            throw invalidStoredHeader();
        }
        MajorCreditorAccountHeaderSummaryResponse response;
        try {
            response = mapper.toResponse(row);
            schemas.validate("MajorCreditorAccountHeaderSummaryResponse", json.writeValueAsBytes(response));
        } catch (RuntimeException exception) {
            // Mapping/schema diagnostics may contain stored personal values. Never propagate them.
            throw invalidStoredHeader();
        }
        return new VersionedResponse<>(response, row.version());
    }

    private static IllegalStateException invalidStoredHeader() {
        return new IllegalStateException("Invalid stored Major creditor header");
    }
}
