package uk.gov.hmcts.opal.authorisation;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.util.SecurityUtil;

import java.util.Objects;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;

@Component
public class MajorCreditorAccountAccess {
    public void requireViewer() {
        var state = SecurityUtil.getOpalJwtAuthenticationTokenForCurrentUser().getUserState();
        if (state == null || state.getDomains() == null) {
            throw denied();
        }
        var domain = state.getDomains().get(Domain.MAINTENANCE);
        if (domain == null || domain.getBusinessUnitUsers() == null
            || domain.getBusinessUnitUsers().stream().filter(Objects::nonNull)
                .noneMatch(unit -> unit.hasPermission(SEARCH_AND_VIEW_ACCOUNTS))) {
            throw denied();
        }
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Search and View Accounts permission is required");
    }
}
