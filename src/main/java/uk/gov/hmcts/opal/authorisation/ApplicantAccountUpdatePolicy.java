package uk.gov.hmcts.opal.authorisation;

import uk.gov.hmcts.opal.dto.ApplicantAccountEdit;
import uk.gov.hmcts.opal.dto.ApplicantAccountUpdateState;

/**
 * Validates the agreed edit semantics, DOB/banking rules and bank-write entitlement.
 * Return whether banking may appear in the response. Missing policy must fail closed.
 * This is deliberately separate from maintenance permission 7 and view permission 11.
 */
public interface ApplicantAccountUpdatePolicy {
    boolean authoriseAndValidate(ApplicantAccountEdit edit, ApplicantAccountUpdateState state, MaintenanceUser user);
}
