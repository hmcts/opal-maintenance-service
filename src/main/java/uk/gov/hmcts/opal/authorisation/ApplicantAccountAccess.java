package uk.gov.hmcts.opal.authorisation;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.hmcts.opal.logging.PersonalDataIpAddress;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;
import uk.gov.hmcts.opal.common.util.SecurityUtil;

import java.util.List;
import java.util.Objects;

import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.VIEW_CREDITOR_BACS;

/** Separates admission to account reads from entitlement to banking content. */
@Component
public class ApplicantAccountAccess {

    public Viewer requireViewer() {
        UserStateV2 state = SecurityUtil.getOpalJwtAuthenticationTokenForCurrentUser().getUserState();
        if (state == null || state.getDomains() == null) {
            throw denied();
        }
        var domain = state.getDomains().get(Domain.MAINTENANCE);
        if (domain == null || domain.getBusinessUnitUsers() == null) {
            throw denied();
        }
        List<BusinessUnitUser> units = domain.getBusinessUnitUsers().stream().filter(Objects::nonNull).toList();
        if (units.stream().noneMatch(unit -> unit.hasPermission(SEARCH_AND_VIEW_ACCOUNTS))) {
            throw denied();
        }
        String ipAddress = PersonalDataIpAddress.normalize(LogUtil.getIpAddress());
        if (ipAddress == null
            && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            ipAddress = PersonalDataIpAddress.normalize(attributes.getRequest().getRemoteAddr());
        }
        return new Viewer(state.getUserId(), ipAddress, units);
    }

    private static AccessDeniedException denied() {
        return new AccessDeniedException("Search and View Accounts permission is required");
    }

    public record Viewer(Long userId, String ipAddress, List<BusinessUnitUser> units) {
        public Viewer {
            units = List.copyOf(units);
        }

        public boolean canViewBanking(Short owningBusinessUnitId) {
            if (owningBusinessUnitId == null) {
                return false;
            }
            List<BusinessUnitUser> matches = units.stream()
                .filter(unit -> owningBusinessUnitId.equals(unit.getBusinessUnitId())).toList();
            return matches.size() == 1 && matches.getFirst().hasPermission(VIEW_CREDITOR_BACS);
        }
    }
}
