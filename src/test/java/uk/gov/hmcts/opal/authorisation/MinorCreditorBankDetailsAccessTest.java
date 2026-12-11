package uk.gov.hmcts.opal.authorisation;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.opal.authorisation.MaintenancePermission.SEARCH_AND_VIEW_ACCOUNTS;

class MinorCreditorBankDetailsAccessTest {

    // Synthetic binding only: no production RM permission number has been assigned by this ticket.
    private static final long BANK_PERMISSION_ID = 987654321L;
    private final MaintenanceUserService users = new MaintenanceUserService();
    private final MinorCreditorBankDetailsAccess access = new MinorCreditorBankDetailsAccess(users, BANK_PERMISSION_ID);

    @AfterEach
    void clearAuthentication() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void missingBindingWithholdsBankDetailsWithoutLookingUpAnIdentity() {
        assertThat(new MinorCreditorBankDetailsAccess(users, null).canView((short) 1)).isFalse();
    }

    @Test
    void matchesTheNumericGrantInTheStoredOwningMaintenanceBusinessUnit() {
        authenticate(Map.of(Domain.MAINTENANCE, units(unit((short) 1, BANK_PERMISSION_ID))));
        assertThat(access.canView((short) 1)).isTrue();
        assertThat(access.canView((short) 2)).isFalse();
        assertThat(access.canView(null)).isFalse();
    }

    @Test
    void anotherBusinessUnitOrFinesDomainCannotSupplyTheGrant() {
        authenticate(Map.of(Domain.MAINTENANCE, units(unit((short) 1, 6L), unit((short) 2, BANK_PERMISSION_ID)),
            Domain.FINES, units(unit((short) 1, BANK_PERMISSION_ID))));
        assertThat(access.canView((short) 1)).isFalse();
    }

    @Test
    void legacyIdAndMatchingDisplayNameAreNotAnAlternativeGrant() {
        var misleading = new BusinessUnitUser("BUU-1", (short) 1,
            Set.of(new Permission(11L, "RM View Creditor Bank Details")));
        authenticate(Map.of(Domain.MAINTENANCE, units(misleading)));
        assertThat(access.canView((short) 1)).isFalse();
    }

    @Test
    void bankViewingDoesNotReplaceGeneralAccountReadPermission() {
        authenticate(Map.of(Domain.MAINTENANCE, units(unit((short) 1, BANK_PERMISSION_ID))));
        assertThat(access.canView((short) 1)).isTrue();
        assertThatThrownBy(() -> users.requireAuthorisedUser((short) 1, SEARCH_AND_VIEW_ACCOUNTS))
            .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void absentMaintenanceDomainWithholdsTheGrant() {
        authenticate(Map.of(Domain.FINES, units(unit((short) 1, BANK_PERMISSION_ID))));
        assertThat(access.canView((short) 1)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L})
    void rejectsNonPositiveConfiguredBindings(long id) {
        assertThatThrownBy(() -> new MinorCreditorBankDetailsAccess(users, id))
            .isInstanceOf(IllegalArgumentException.class).hasMessage("Bank-view permission ID must be positive");
    }

    private static BusinessUnitUser unit(short id, long permission) {
        return new BusinessUnitUser("BUU-" + id, id, Set.of(new Permission(permission, "Synthetic permission")));
    }

    private static DomainBusinessUnitUsers units(BusinessUnitUser... users) {
        return new DomainBusinessUnitUsers(List.of(users));
    }

    private static void authenticate(Map<Domain, DomainBusinessUnitUsers> domains) {
        var state = UserStateV2.builder().userId(123L).name("Synthetic Viewer")
            .domains(domains).build();
        var jwt = Jwt.withTokenValue("synthetic-test-token").header("alg", "none").claim("sub", "synthetic-viewer")
            .issuedAt(Instant.EPOCH).expiresAt(Instant.EPOCH.plusSeconds(60)).build();
        SecurityContextHolder.getContext().setAuthentication(
            new OpalJwtAuthenticationToken(state, Domain.MAINTENANCE, jwt, List.of(), null));
    }
}
