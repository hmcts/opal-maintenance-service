package uk.gov.hmcts.opal.authorisation;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.PermissionDescriptor;

/** Binds the independently delivered RM bank-view permission without inventing a catalogue ID. */
@Component
public class MinorCreditorBankDetailsAccess {

    private final MaintenanceUserService users;
    private final PermissionDescriptor permission;

    public MinorCreditorBankDetailsAccess(
        MaintenanceUserService users,
        @Value("${opal.account-details.bank-view-permission-id:#{null}}") Long permissionId
    ) {
        if (permissionId != null && permissionId <= 0) {
            throw new IllegalArgumentException("Bank-view permission ID must be positive");
        }
        this.users = users;
        this.permission = permissionId == null ? null : new Permission(permissionId, "RM View Creditor Bank Details");
    }

    public boolean canView(Short owningBusinessUnitId) {
        // Until the canonical User catalogue ID is configured, nested banking stays withheld.
        return permission != null && users.hasPermission(owningBusinessUnitId, permission);
    }
}
