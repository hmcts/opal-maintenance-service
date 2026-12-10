package uk.gov.hmcts.opal.repository;

import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.dto.ApplicantAccountEdit;
import uk.gov.hmcts.opal.dto.ApplicantAccountUpdateResult;
import uk.gov.hmcts.opal.dto.ApplicantAccountUpdateState;

import java.time.Instant;
import java.util.List;

/**
 * Mockable database adapter, not a declaration of SQL procedure signatures.
 * Every method must use the caller's transaction and connection. Lock the governing creditor before
 * returning at most two Applicant associations. Save must preserve identities and withheld banking,
 * allocate child IDs, maintain per-entity timestamps only for effective entity changes, and report
 * changed personal subjects including removed contacts. Empty results mean not found.
 * Implement audit snapshots/cleanup and ACCOUNT_DETAILS using the DB team's confirmed contract.
 */
public interface ApplicantAccountUpdateDataSource {
    List<ApplicantAccountUpdateState> lockApplicants(Long applicantAccountId);

    void initialiseAudit(ApplicantAccountUpdateState before, MaintenanceUser user);

    ApplicantAccountUpdateResult save(ApplicantAccountUpdateState before, ApplicantAccountEdit edit,
                                      MaintenanceUser user, Instant occurredAt);

    void flush();

    void finaliseAudit(ApplicantAccountUpdateState before, MaintenanceUser user);

    long incrementVersion(Long applicantAccountId, long expectedVersion);
}
