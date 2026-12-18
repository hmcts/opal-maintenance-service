package uk.gov.hmcts.opal.support;

import org.springframework.security.oauth2.jwt.Jwt;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.common.spring.security.OpalJwtAuthenticationToken;
import uk.gov.hmcts.opal.common.user.authorisation.model.BusinessUnitUser;
import uk.gov.hmcts.opal.common.user.authorisation.model.Domain;
import uk.gov.hmcts.opal.common.user.authorisation.model.DomainBusinessUnitUsers;
import uk.gov.hmcts.opal.common.user.authorisation.model.Permission;
import uk.gov.hmcts.opal.common.user.authorisation.model.UserStateV2;
import uk.gov.hmcts.opal.generated.model.NoteAccountType;
import uk.gov.hmcts.opal.generated.model.NoteAddRequest;
import uk.gov.hmcts.opal.generated.model.NoteInput;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** HTTP fixtures shared by Notes acceptance and concurrency tests, with a fictional authenticated actor. */
public final class AccountNoteRequests {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private AccountNoteRequests() {
    }

    public static String body(NoteAccountType type, long id, String text) {
        return JSON.writeValueAsString(new NoteAddRequest().note(new NoteInput().recordType(type)
            .recordId(Long.toString(id)).noteType(NoteInput.NoteTypeEnum.NT).noteText(text)));
    }

    public static OpalJwtAuthenticationToken token(short businessUnitId, long... permissionIds) {
        return token(businessUnitId, "BUU-1", "David Morgan", permissionIds);
    }

    private static OpalJwtAuthenticationToken token(short businessUnitId, String businessUnitUserId,
                                                    String displayName, long... permissionIds) {
        var permissions = Arrays.stream(permissionIds)
            .mapToObj(id -> new Permission(id, id == 32 ? "RM Add Account Notes" : "Other permission"))
            .collect(Collectors.toSet());
        var state = UserStateV2.builder().userId(123L).name(displayName)
            .domains(Map.of(Domain.MAINTENANCE, new DomainBusinessUnitUsers(List.of(
                new BusinessUnitUser(businessUnitUserId, businessUnitId, permissions))))).build();
        var jwt = Jwt.withTokenValue("synthetic-notes-token").header("alg", "none").claim("sub", "notes-test-user")
            .issuedAt(Instant.EPOCH).expiresAt(Instant.EPOCH.plusSeconds(60)).build();
        return new OpalJwtAuthenticationToken(state, Domain.MAINTENANCE, jwt, List.of(), null);
    }

    public static OpalJwtAuthenticationToken tokenWithAuthor(String businessUnitUserId, String displayName) {
        return token(AccountNoteDatabaseFixture.OWNING_BU, businessUnitUserId, displayName, 32);
    }
}
