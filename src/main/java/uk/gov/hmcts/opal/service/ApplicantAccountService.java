package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountAccess;
import uk.gov.hmcts.opal.dto.VersionedResponse;
import uk.gov.hmcts.opal.exception.ApplicantAccountNotFoundException;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.logging.ApplicantAccountPersonalDataLogging;
import uk.gov.hmcts.opal.mapper.ApplicantAccountMapper;
import uk.gov.hmcts.opal.repository.ApplicantAccountRepository;

@Service
@RequiredArgsConstructor
public class ApplicantAccountService {

    private final ApplicantAccountRepository repository;
    private final ApplicantAccountAccess access;
    private final ApplicantAccountMapper mapper;
    private final ApplicantAccountPersonalDataLogging personalDataLogging;

    @Transactional(readOnly = true)
    public VersionedResponse<ApplicantAccountGetResponse> getApplicantAccount(Long applicantAccountId) {
        access.requireAccountView();
        var matches = repository.findByAccountId(applicantAccountId);
        if (matches.isEmpty()) {
            throw new ApplicantAccountNotFoundException();
        }
        if (matches.size() != 1) {
            throw new IllegalStateException("Ambiguous Applicant association");
        }
        var data = matches.getFirst();
        var version = data.account().path("version_number");
        if (!version.isIntegralNumber() || !version.canConvertToLong() || version.asLong() < 0) {
            throw new IllegalStateException("Invalid Applicant account version");
        }
        short businessUnitId = (short) data.account().path("business_unit_id").asInt();
        var response = mapper.toResponse(data, access.canViewBanking(businessUnitId));
        personalDataLogging.publish(data, response);
        return new VersionedResponse<>(response, version.asLong());
    }
}
