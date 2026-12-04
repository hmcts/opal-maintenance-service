package uk.gov.hmcts.opal.repository;

import uk.gov.hmcts.opal.dto.ApplicantAccountAtAGlanceData;
import java.util.List;

/** Production view adapter pending; implementations return at most two matching Applicant associations. */
public interface ApplicantAccountAtAGlanceDataSource {
    List<ApplicantAccountAtAGlanceData> findApplicants(Long applicantAccountId);
}
