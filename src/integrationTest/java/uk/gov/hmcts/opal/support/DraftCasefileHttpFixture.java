package uk.gov.hmcts.opal.support;

import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.test.web.servlet.ResultActions;
import uk.gov.hmcts.opal.authorisation.MaintenancePermission;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import static org.hamcrest.Matchers.endsWith;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

public final class DraftCasefileHttpFixture {

    private DraftCasefileHttpFixture() {
    }

    public static String requestBody() throws IOException {
        return new ClassPathResource("draft-casefile/minimal-request.json").getContentAsString(StandardCharsets.UTF_8);
    }

    public static String pdplUnavailable(ResultActions result) throws Exception {
        return result.andExpect(status().isServiceUnavailable())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
            .andExpect(header().doesNotExist("ETag"))
            .andExpect(jsonPath("$.type").value(endsWith("/downstream-service-unavailable")))
            .andExpect(jsonPath("$.detail").value("The personal data logging queue is currently unavailable"))
            .andExpect(jsonPath("$.operation_id").isNotEmpty())
            .andExpect(jsonPath("$.draft_casefile_id").doesNotExist())
            .andExpect(jsonPath("$.casefile").doesNotExist())
            .andExpect(jsonPath("$.casefile_snapshot").doesNotExist())
            .andExpect(jsonPath("$.summaries").doesNotExist())
            .andReturn().getResponse().getContentAsString();
    }

    public static OpalJwtAuthenticationToken token(short businessUnitId) {
        return token(businessUnitId, MaintenancePermission.CREATE_MANAGE_DRAFT_CASEFILES);
    }

    public static OpalJwtAuthenticationToken token(short businessUnitId, MaintenancePermission... permissions) {
        Set<Permission> granted = Arrays.stream(permissions)
            .map(permission -> new Permission(permission.getId(), permission.getDescription()))
            .collect(Collectors.toSet());
        return token(businessUnitId, 123L, "BUU-1", granted);
    }

    public static OpalJwtAuthenticationToken token(short businessUnitId, long userId, String businessUnitUserId,
                                                   Set<Permission> permissions) {
        UserStateV2 state = UserStateV2.builder().userId(userId).name("Synthetic Submitter")
            .domains(Map.of(Domain.MAINTENANCE, new DomainBusinessUnitUsers(List.of(
                new BusinessUnitUser(businessUnitUserId, businessUnitId, permissions))))).build();
        Jwt jwt = Jwt.withTokenValue("synthetic-test-token").header("alg", "none").claim("sub", "synthetic-user")
            .issuedAt(Instant.EPOCH).expiresAt(Instant.EPOCH.plusSeconds(60)).build();
        return new OpalJwtAuthenticationToken(state, Domain.MAINTENANCE, jwt, List.of(), null);
    }
}
