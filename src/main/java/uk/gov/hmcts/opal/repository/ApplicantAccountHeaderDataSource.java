package uk.gov.hmcts.opal.repository;

import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;

import java.util.List;

/**
 * Persistence boundary for the Applicant header view. Return at most two distinct Applicant associations
 * so the reader can reject ambiguity. The adapter owns matching order-term eligibility and the all-date
 * sum of transaction_amount where payment_processed IS FALSE, including empty-set zero for creditors.
 */
public interface ApplicantAccountHeaderDataSource {
    List<ApplicantAccountHeaderData> findApplicants(Long applicantAccountId);
}
