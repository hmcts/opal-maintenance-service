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

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MajorCreditorAccountAccessTest {
    private final MajorCreditorAccountAccess access = new MajorCreditorAccountAccess();

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void searchAndViewInAnyMaintenanceUnitPermitsAdmission() {
        authenticate(Map.of(Domain.MAINTENANCE, domain(6L)));
        assertThatCode(access::requireViewer).doesNotThrowAnyException();
    }

    @Test
    void unrelatedPermissionOrFinesDomainDoesNotGrantAccess() {
        for (var domains : List.of(Map.of(Domain.MAINTENANCE, domain(11L)), Map.of(Domain.FINES, domain(6L)),
            Map.<Domain, DomainBusinessUnitUsers>of())) {
            authenticate(domains);
            assertThatThrownBy(access::requireViewer).isInstanceOf(AccessDeniedException.class);
        }
    }

    @Test
    void missingOrEmptyMaintenanceUnitsDenyAccess() {
        for (var domain : List.of(new DomainBusinessUnitUsers(null), new DomainBusinessUnitUsers(List.of()))) {
            // The shared token constructor requires valid state; inject malformed cached state afterwards.
            var state = authenticate(Map.of());
            state.setDomains(Map.of(Domain.MAINTENANCE, domain));
            assertThatThrownBy(access::requireViewer).isInstanceOf(AccessDeniedException.class);
        }
        var state = authenticate(Map.of());
        state.setDomains(null);
        assertThatThrownBy(access::requireViewer).isInstanceOf(AccessDeniedException.class);
    }

    private static DomainBusinessUnitUsers domain(Long permission) {
        return new DomainBusinessUnitUsers(List.of(new BusinessUnitUser("SYNTHETIC", (short) 1,
            Set.of(new Permission(permission, "Synthetic permission")))));
    }

    private static UserStateV2 authenticate(Map<Domain, DomainBusinessUnitUsers> domains) {
        var state = UserStateV2.builder().userId(123L).name("Synthetic User").domains(domains).build();
        var jwt = Jwt.withTokenValue("synthetic-test-token").header("alg", "none")
            .claim("sub", "synthetic-user").build();
        SecurityContextHolder.getContext().setAuthentication(
            new OpalJwtAuthenticationToken(state, Domain.MAINTENANCE, jwt, List.of(), null));
        return state;
    }
}
