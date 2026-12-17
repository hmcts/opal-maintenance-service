package uk.gov.hmcts.opal.authorisation;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.PermissionDescriptor;
import uk.gov.hmcts.opal.common.util.SecurityUtil;

import java.util.List;

@Component
public class ApplicantAccountAccess {

    public void requireAccountView() {
        if (units().stream().noneMatch(unit -> permitted(unit, MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS))) {
            throw new AccessDeniedException("Search and View Accounts permission is required");
        }
    }

    public boolean canViewBanking(Short businessUnitId) {
        return businessUnitId != null && units().stream()
            .anyMatch(unit -> unit != null && businessUnitId.equals(unit.getBusinessUnitId())
                && permitted(unit, MaintenancePermission.VIEW_CREDITOR_BACS));
    }

    private List<BusinessUnitUser> units() {
        var token = SecurityUtil.getOpalJwtAuthenticationTokenForCurrentUser();
        var state = token.getUserState();
        if (state == null || state.getUserId() == null || state.getDomains() == null) {
            return List.of();
        }
        var domain = state.getDomains().get(Domain.MAINTENANCE);
        return domain == null || domain.getBusinessUnitUsers() == null
            ? List.of() : domain.getBusinessUnitUsers();
    }

    private boolean permitted(BusinessUnitUser unit, PermissionDescriptor permission) {
        return unit != null && unit.getBusinessUnitId() != null && unit.getBusinessUnitUserId() != null
            && !unit.getBusinessUnitUserId().isBlank() && unit.getPermissions() != null
            && unit.hasPermission(permission);
    }
}
