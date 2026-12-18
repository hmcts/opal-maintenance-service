package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderSummaryResponse;
import uk.gov.hmcts.opal.mapper.ApplicantAccountHeaderMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountHeaderRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

@Service
@RequiredArgsConstructor
public class ApplicantAccountHeaderService {
    private final ApplicantAccountHeaderRepository repository;
    private final ApplicantAccountAccess access;
    private final ApplicantAccountHeaderMapper mapper;
    private final ObjectMapper json;
    private final OpenApiSchemaValidator validator;

    @Transactional(readOnly = true)
    public VersionedResponse<ApplicantAccountHeaderSummaryResponse> getApplicantAccountHeaderSummary(Long accountId) {
        access.requireAccountView();
        var matches = repository.findByAccountId(accountId);
        if (matches.isEmpty()) {
            throw new ApplicantAccountNotFoundException();
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Ambiguous Applicant association");
        }
        var data = matches.getFirst();
        if (Boolean.FALSE.equals(data.accountExists())) {
            throw new ApplicantAccountNotFoundException();
        }
        if (!Boolean.TRUE.equals(data.accountExists()) || data.applicantAccountId() == null
            || !data.applicantAccountId().equals(accountId)
            || data.versionNumber() == null || data.versionNumber() < 0 || data.isCreditor() == null) {
            throw new IllegalStateException("Invalid Applicant header projection");
        }
        ApplicantAccountHeaderSummaryResponse response;
        try {
            response = mapper.toResponse(data);
            validator.validate("ApplicantAccountHeaderSummaryResponse", json.writeValueAsBytes(response));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Invalid Applicant header representation");
        }
        return new VersionedResponse<>(response, data.versionNumber());
    }
}
