package uk.gov.hmcts.opal.mapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.dto.ApplicantAccountData;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountMapperTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private ApplicantAccountMapper mapper;

    @BeforeEach
    void setUp() throws IOException {
        mapper = new ApplicantAccountMapper(JSON, Clock.fixed(Instant.parse("2026-12-17T12:00:00Z"), ZoneOffset.UTC),
            new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
                .getResources("classpath*:openapi-bundled.yaml")));
    }

    @Test
    void mapsIndividualWithDistinctIdsBothPartyIdsAgeAliasesAndNoRespondentOnlyFields() {
        JsonNode result = JSON.valueToTree(mapper.toResponse(data(account(), party()), false));
        assertThat(result.path("respondent_account_id").asString()).isEqualTo("9000000001");
        JsonNode applicant = result.path("applicant_account_party");
        assertThat(applicant.path("applicant_account_party_id").asString()).isEqualTo("9000000002");
        assertThat(applicant.path("applicant_account_id").asString()).isEqualTo("9000000003");
        assertThat(applicant.path("party_id").asString()).isEqualTo("9000000004");
        assertThat(applicant.at("/party_details/party_id").asString()).isEqualTo("9000000004");
        assertThat(applicant.at("/party_details/individual_details/age").asString()).isEqualTo("26");
        assertThat(applicant.at("/party_details/individual_details/aliases/0/alias_id").asString())
            .isEqualTo("9000000005");
        assertThat(applicant.at("/party_details/individual_details/aliases/0/sequence_number").asInt()).isEqualTo(2);
        assertThat(applicant.has("bank_account_type")).isFalse();
        assertThat(result.toString()).doesNotContain("national_insurance_number", "restriction_reason", "BANK_SECRET");
    }

    @Test
    void mapsSurnameOnlyApplicantWithNullForenamesOmittedFromValidResponse() throws IOException {
        ObjectNode party = party();
        party.putNull("forenames");
        JsonNode result = JSON.valueToTree(mapper.toResponse(data(account(), party), false));
        JsonNode individual = result.at("/applicant_account_party/party_details/individual_details");
        assertThat(individual.path("surname").asString()).isEqualTo("Applicant");
        assertThat(individual.has("forenames")).isFalse();
        new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"))
            .validate("ApplicantAccountGetResponse", JSON.writeValueAsBytes(result));
    }

    @Test
    void organisationOmitsIndividualOnlyDetailsEvenIfStored() {
        ObjectNode party = party();
        party.put("organisation", true).put("organisation_name", "Synthetic Organisation")
            .put("foreign_authority_reference", "SYNTH");
        ApplicantAccountData stored = data(account(), party);
        var withContact = new ApplicantAccountData(stored.account(), stored.party(), JSON.readTree("""
            {"name_organisation":"Synthetic contact","relationship":"Synthetic relationship",
             "address_line_1":"Synthetic contact address","country":1}
            """), stored.aliases(), stored.respondentAccountId(), stored.relationshipId());
        JsonNode result = JSON.valueToTree(mapper.toResponse(withContact, false));
        JsonNode details = result.at("/applicant_account_party/party_details");
        assertThat(details.has("individual_details")).isFalse();
        assertThat(details.at("/organisation_details/foreign_authority_reference").asString()).isEqualTo("SYNTH");
        assertThat(result.at("/applicant_account_party").has("third_party_details")).isFalse();
    }

    @Test
    void nonUkBankingTakesPrecedenceAndCannotExposeUnknownStoredKeys() {
        ObjectNode account = account();
        account.set("non_uk_bank_detail", JSON.readTree("""
            {"account_name":"Synthetic","payment_reference":"SYNTH","unexpected":"BANK_SECRET"}
            """));
        JsonNode result = JSON.valueToTree(mapper.toResponse(data(account, party()), true));
        JsonNode banking = result.at("/applicant_account_party/bank_account_type");
        assertThat(banking.path("bank_account_type").asString()).isEqualTo("Non-UK Bank");
        assertThat(banking.has("uk_bank_details")).isFalse();
        assertThat(banking.path("non_uk_bank_details").has("unexpected")).isFalse();
    }

    @Test
    void ukBankingAndEmptyBankingProduceExclusiveSelections() {
        JsonNode uk = JSON.valueToTree(mapper.toResponse(data(account(), party()), true));
        assertThat(uk.at("/applicant_account_party/bank_account_type/bank_account_type").asString())
            .isEqualTo("UK Bank");
        ObjectNode account = account();
        account.remove(java.util.List.of("bank_account_name", "bank_account_number",
            "bank_sort_code", "bank_account_reference"));
        JsonNode none = JSON.valueToTree(mapper.toResponse(data(account, party()), true));
        assertThat(none.at("/applicant_account_party/bank_account_type/bank_account_type").asString())
            .isEqualTo("None or not applicable");
        assertThat(none.at("/applicant_account_party/bank_account_type").size()).isEqualTo(1);
    }

    @Test
    void rejectsIncompleteVisibleBankingButDoesNotValidateWithheldBankValues() {
        ObjectNode account = account();
        account.remove("bank_sort_code");
        assertThatThrownBy(() -> mapper.toResponse(data(account, party()), true))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid Applicant account representation");
        assertThat(JSON.valueToTree(mapper.toResponse(data(account, party()), false))
            .at("/applicant_account_party").has("bank_account_type")).isFalse();
    }

    private static ApplicantAccountData data(ObjectNode account, ObjectNode party) {
        return new ApplicantAccountData(account, party, JSON.nullNode(), JSON.readTree("""
            [{"alias_id":9000000005,"sequence_number":2,"forenames":"Synthetic","surname":"Alias"}]
            """), 9000000001L, 9000000002L);
    }

    private static ObjectNode party() {
        return (ObjectNode) JSON.readTree("""
            {"party_id":9000000004,"organisation":false,"forenames":"Synthetic","surname":"Applicant",
             "birth_date":"2000-12-17","address_line_1":"Synthetic address","country_id":1,
             "restrict_personal_information":false,"restriction_reason":"STALE_SECRET",
             "national_insurance_number":"PRIVATE_SECRET"}
            """);
    }

    private static ObjectNode account() {
        return (ObjectNode) JSON.readTree("""
            {"creditor_account_id":9000000003,"minor_creditor_party_id":9000000004,
             "business_unit_id":1,"account_number":"SYNTH","version_number":7,
             "bank_account_name":"Synthetic","bank_account_number":"12345678",
             "bank_sort_code":"123456","bank_account_reference":"SYNTH"}
            """);
    }
}
