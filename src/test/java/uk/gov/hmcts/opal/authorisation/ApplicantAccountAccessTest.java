package uk.gov.hmcts.opal.authorisation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountAccessTest {

    private final ApplicantAccountAccess access = new ApplicantAccountAccess();

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
        org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes();
    }

    @Test
    void permitsAccountViewingButWithholdsBankingGrantedOnlyInAnotherUnit() {
        authenticate(Domain.MAINTENANCE, unit((short) 44, 6L), unit((short) 45, 11L));
        var viewer = access.requireViewer();
        assertThat(viewer.canViewBanking((short) 44)).isFalse();
        assertThat(viewer.canViewBanking((short) 45)).isTrue();
        assertThat(viewer.canViewBanking(null)).isFalse();
    }

    @Test
    void usesExistingPermissionElevenForTheOwningMaintenanceUnit() {
        authenticate(Domain.MAINTENANCE, unit((short) 44, 6L, 11L));
        assertThat(access.requireViewer().canViewBanking((short) 44)).isTrue();
    }

    @Test
    void doesNotUseFinesDomainPermissionsToGrantMaintenanceAccess() {
        authenticate(Domain.FINES, unit((short) 44, 6L, 11L));
        assertThatThrownBy(access::requireViewer).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void bankPermissionAloneDoesNotGrantAccountViewing() {
        authenticate(Domain.MAINTENANCE, unit((short) 44, 11L));
        assertThatThrownBy(access::requireViewer).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void usesTheRequestAddressWhenCorrelationMetadataHasNoIpAddress() {
        var request = new org.springframework.mock.web.MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.25");
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
            new org.springframework.web.context.request.ServletRequestAttributes(request));
        authenticate(Domain.MAINTENANCE, unit((short) 44, 6L));
        assertThat(access.requireViewer().ipAddress()).isEqualTo("192.0.2.25");
    }

    private static BusinessUnitUser unit(short id, Long... permissions) {
        Set<Permission> grants = java.util.Arrays.stream(permissions)
            .map(value -> new Permission(value, "Synthetic permission"))
            .collect(java.util.stream.Collectors.toSet());
        return new BusinessUnitUser("SYNTHETIC", id, grants);
    }

    private static void authenticate(Domain domain, BusinessUnitUser... units) {
        var state = UserStateV2.builder().userId(123L).name("Synthetic User")
            .domains(Map.of(domain, new DomainBusinessUnitUsers(List.of(units)))).build();
        Jwt jwt = Jwt.withTokenValue("synthetic-test-token").header("alg", "none")
            .claim("sub", "synthetic-user").build();
        SecurityContextHolder.getContext().setAuthentication(
            new OpalJwtAuthenticationToken(state, domain, jwt, List.of(), null));
    }
}
