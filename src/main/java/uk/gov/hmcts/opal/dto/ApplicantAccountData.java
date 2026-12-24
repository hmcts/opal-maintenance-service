package uk.gov.hmcts.opal.dto;

import tools.jackson.databind.JsonNode;

/** Internal read projection; never expose stored rows directly in an HTTP response. */
public record ApplicantAccountData(JsonNode account, JsonNode party, JsonNode thirdParty, JsonNode aliases,
                                   Long respondentAccountId, Long relationshipId) {
}
