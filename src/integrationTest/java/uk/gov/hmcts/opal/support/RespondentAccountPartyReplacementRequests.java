package uk.gov.hmcts.opal.support;

import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.core.io.ClassPathResource;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.generated.model.RespondentAccountReplacePartyRequest;

import java.io.IOException;

public final class RespondentAccountPartyReplacementRequests {
    private static final JsonMapper JSON = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();

    private RespondentAccountPartyReplacementRequests() {
    }

    public static ObjectNode json() {
        try (var input = new ClassPathResource("db/account-details/respondent-party-replacement-request.json")
            .getInputStream()) {
            return (ObjectNode) JSON.readTree(input);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to load the replacement request fixture", exception);
        }
    }

    public static RespondentAccountReplacePartyRequest request() {
        return JSON.treeToValue(json(), RespondentAccountReplacePartyRequest.class);
    }
}
