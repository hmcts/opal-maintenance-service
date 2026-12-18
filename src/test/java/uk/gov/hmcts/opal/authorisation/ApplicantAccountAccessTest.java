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
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountAccessTest {

    private final ApplicantAccountAccess access = new ApplicantAccountAccess();

    @AfterEach
    void clearSecurity() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void viewPermissionInAnyMaintenanceUnitAllowsReadButBankingRequiresOwningUnit() {
        authenticate(Domain.MAINTENANCE, List.of(
            new BusinessUnitUser("SYNTH-1", (short) 1, Set.of()),
            new BusinessUnitUser("SYNTH-2", (short) 2,
                Set.of(new Permission(6L, "View"), new Permission(11L, "Bank")))));
        assertThatCode(access::requireAccountView).doesNotThrowAnyException();
        assertThat(access.canViewBanking((short) 1)).isFalse();
        assertThat(access.canViewBanking((short) 2)).isTrue();
    }

    @Test
    void finesPermissionsCannotAuthorizeMaintenanceAccount() {
        authenticate(Domain.FINES, List.of(new BusinessUnitUser("SYNTH-1", (short) 1,
            Set.of(new Permission(6L, "View"), new Permission(11L, "Bank")))));
        assertThatThrownBy(access::requireAccountView).isInstanceOf(AccessDeniedException.class);
        assertThat(access.canViewBanking((short) 1)).isFalse();
    }

    @Test
    void bankPermissionAloneCannotAuthorizeAccountViewing() {
        authenticate(Domain.MAINTENANCE, List.of(new BusinessUnitUser("SYNTH-1", (short) 1,
            Set.of(new Permission(11L, "Bank")))));
        assertThatThrownBy(access::requireAccountView).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void missingPermissionsOrBusinessUnitIdentityFailClosed() {
        var missingPermissions = new BusinessUnitUser("SYNTH-1", (short) 1, Set.of());
        authenticate(Domain.MAINTENANCE, List.of(missingPermissions,
            new BusinessUnitUser(null, (short) 2, Set.of(new Permission(6L, "View")))));
        assertThatThrownBy(access::requireAccountView).isInstanceOf(AccessDeniedException.class);
        assertThat(access.canViewBanking((short) 1)).isFalse();
    }

    private static void authenticate(Domain domain, List<BusinessUnitUser> units) {
        var state = UserStateV2.builder().userId(123L).name("Synthetic User")
            .domains(Map.of(domain, new DomainBusinessUnitUsers(units))).build();
        var jwt = Jwt.withTokenValue("synthetic-token").header("alg", "none").claim("sub", "synthetic").build();
        SecurityContextHolder.getContext().setAuthentication(
            new OpalJwtAuthenticationToken(state, domain, jwt, List.of(), null));
    }
}
