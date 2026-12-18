package uk.gov.hmcts.opal.authorisation;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import uk.gov.hmcts.common.exceptions.standard.UnauthorizedException;
import uk.gov.hmcts.opal.common.logging.LogUtil;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.PermissionDescriptor;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;
import uk.gov.hmcts.opal.common.util.SecurityUtil;
import uk.gov.hmcts.opal.logging.PersonalDataIpAddress;

import java.util.Arrays;
import java.util.Optional;
import java.util.stream.Collectors;

@Service
public class MaintenanceUserService {

    /**
     * Reads the authenticated user's details from the security context,
     * supplied by User Service, and checks they hold at least one accepted permission
     * within the requested Maintenance business unit.
     *
     * <p>Each user has a separate set of permissions for each business unit they belong to.
     * A business unit user represents that link and its permission set.
     *
     * @return the authorised user's IDs, display name and IP address
     * @throws UnauthorizedException if the current authentication is not an Opal JWT token
     * @throws AccessDeniedException if the required user details or permission are missing
     */
    public MaintenanceUser requireAuthorisedUser(Short businessUnitId, MaintenancePermission... acceptedPermissions) {
        if (acceptedPermissions.length == 0) {
            throw new IllegalArgumentException("At least one permission is required");
        }
        OpalJwtAuthenticationToken token = SecurityUtil.getOpalJwtAuthenticationTokenForCurrentUser();
        if (token.getUserState() == null) {
            throw new AccessDeniedException("Authenticated user state is unavailable");
        }

        UserStateV2 userState = token.getUserState();
        if (userState.getDomains() == null) {
            throw new AccessDeniedException("Authenticated user state is unavailable");
        }

        DomainBusinessUnitUsers maintenanceBusinessUnitUsers = userState.getDomains().get(Domain.MAINTENANCE);
        BusinessUnitUser businessUnitUser = Optional.ofNullable(maintenanceBusinessUnitUsers)
            .filter(value -> value.getBusinessUnitUsers() != null && businessUnitId != null)
            .flatMap(value -> value.getBusinessUnitUserForBusinessUnit(businessUnitId))
            .orElseThrow(() -> new AccessDeniedException("No user identity for the requested Business Unit"));

        if (userState.getUserId() == null || isBlank(userState.getName())
            || isBlank(businessUnitUser.getBusinessUnitUserId())) {
            throw new AccessDeniedException("Authenticated user identity is incomplete");
        }
        if (businessUnitUser.getPermissions() == null
            || Arrays.stream(acceptedPermissions).noneMatch(businessUnitUser::hasPermission)) {
            String descriptions = Arrays.stream(acceptedPermissions)
                .map(MaintenancePermission::getDescription).collect(Collectors.joining(" or "));
            throw new AccessDeniedException(descriptions + " permission is required");
        }

        return new MaintenanceUser(userState.getUserId(), businessUnitUser.getBusinessUnitUserId(),
            userState.getName(), requestIpAddress());
    }

    /** Checks an optional field-level grant without turning its absence into rejection of the whole account read. */
    public boolean hasPermission(Short businessUnitId, PermissionDescriptor permission) {
        if (businessUnitId == null) {
            return false;
        }
        var token = SecurityUtil.getOpalJwtAuthenticationTokenForCurrentUser();
        return Optional.ofNullable(token.getUserState())
            .map(UserStateV2::getDomains)
            .map(domains -> domains.get(Domain.MAINTENANCE))
            .filter(domain -> domain.getBusinessUnitUsers() != null)
            .flatMap(domain -> domain.getBusinessUnitUserForBusinessUnit(businessUnitId))
            .filter(user -> user.getPermissions() != null)
            .map(user -> user.hasPermission(permission))
            .orElse(false);
    }

    private String requestIpAddress() {
        String address = PersonalDataIpAddress.normalize(LogUtil.getIpAddress());
        if (address == null
            && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes) {
            return PersonalDataIpAddress.normalize(attributes.getRequest().getRemoteAddr());
        }
        return address;
    }

    private boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
