package uk.gov.hmcts.opal.authorisation;

import lombok.Getter;
import lombok.RequiredArgsConstructor;
import uk.gov.hmcts.opal.common.user.authorisation.model.PermissionDescriptor;

@Getter
@RequiredArgsConstructor
public enum MaintenancePermission implements PermissionDescriptor {
    SEARCH_AND_VIEW_ACCOUNTS(6L, "Search and View Accounts"),
    ACCOUNT_MAINTENANCE(7L, "Account Maintenance"),
    // Temporary catalogue mapping until the dedicated RM bank-view permission is supplied.
    VIEW_CREDITOR_BACS(11L, "View Creditor BACS"),
    CREATE_MANAGE_DRAFT_CASEFILES(21L, "Create and Manage Draft Casefiles"),
    CHECK_VALIDATE_DRAFT_CASEFILES(22L, "Check and validate draft Casefiles");

    private final long id;
    private final String description;
}
