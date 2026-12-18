package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAtAGlanceGetResponse;
import uk.gov.hmcts.opal.logging.ApplicantAccountSummaryPersonalDataLogging;
import uk.gov.hmcts.opal.mapper.ApplicantAccountSummaryMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountSummaryRepository;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.time.Clock;

@Service
@RequiredArgsConstructor
public class ApplicantAccountSummaryService {
    private final ApplicantAccountSummaryRepository repository;
    private final ApplicantAccountAccess access;
    private final ApplicantAccountSummaryMapper mapper;
    private final ApplicantAccountSummaryPersonalDataLogging personalDataLogging;
    private final ObjectMapper json;
    private final OpenApiSchemaValidator validator;
    private final Clock clock;

    @Transactional(readOnly = true)
    public VersionedResponse<ApplicantAccountAtAGlanceGetResponse> getApplicantAccountAtAGlance(Long accountId) {
        access.requireAccountView();
        var matches = repository.findByAccountId(accountId);
        if (matches.isEmpty()) {
            throw new ApplicantAccountNotFoundException();
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Ambiguous Applicant association");
        }
        var data = matches.getFirst();
        if (data.versionNumber() == null || data.versionNumber() < 0 || data.isCreditor() == null
            || data.applicantAccountId() == null || !data.applicantAccountId().equals(accountId)
            || data.respondentPartyId() == null || data.partyId() == null) {
            throw new IllegalStateException("Invalid Applicant summary projection");
        }
        ApplicantAccountAtAGlanceGetResponse response;
        try {
            response = mapper.toResponse(data, clock);
            validator.validate("ApplicantAccountAtAGlanceGetResponse", json.writeValueAsBytes(response));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Invalid Applicant summary representation");
        }
        personalDataLogging.publish(data, response);
        return new VersionedResponse<>(response, data.versionNumber());
    }
}
