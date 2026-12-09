package uk.gov.hmcts.opal.validator;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountHeaderSummaryResponse;

import java.math.BigDecimal;
import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountHeaderSchemaTest {
    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static OpenApiSchemaValidator schemas;

    @BeforeAll
    static void loadSchema() throws Exception {
        schemas = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void acceptsIndividualCreditorHeaderWithoutOptionalTitle() {
        assertThatCode(() -> validate(valid())).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"applicant_account_id", "respondent_account_id", "applicant_account_party_id",
        "party_id", "account_number", "business_unit_id", "version", "party_details",
        "account_status_reference", "is_creditor", "has_outstanding_case_hearing"})
    void requiresEveryRootHeaderField(String field) {
        var body = valid();
        body.remove(field);
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"applicant_account_id", "respondent_account_id", "applicant_account_party_id", "party_id"})
    void requiresPositiveDecimalStringIdentities(String field) {
        var body = valid();
        body.put(field, 101);
        rejects(body);
        body.put(field, "0");
        rejects(body);
        body.put(field, "-1");
        rejects(body);
    }

    @Test
    void acceptsSurnameOnlyIndividualButStillRequiresSurname() {
        var body = valid();
        var individual = (ObjectNode) body.at("/party_details/individual_details");
        individual.remove("forenames");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        individual.remove("surname");
        rejects(body);
    }

    @Test
    void rejectsUnknownStatusAndMismatchedDisplayName() {
        var body = valid();
        var status = (ObjectNode) body.path("account_status_reference");
        status.put("account_status_display_name", "Completed");
        rejects(body);
        status.put("account_status_code", "C");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        status.put("account_status_code", "X");
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"account_status_code", "account_status_display_name"})
    void requiresBothStatusProperties(String field) {
        var body = valid();
        ((ObjectNode) body.path("account_status_reference")).remove(field);
        rejects(body);
    }

    @Test
    void onlyAcceptsFalseHearingValue() {
        var body = valid();
        body.put("has_outstanding_case_hearing", true);
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"awaiting_payout", "payment_hold"})
    void requiresBothPayoutPropertiesForCreditors(String field) {
        var body = valid();
        body.remove(field);
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"awaiting_payout", "payment_hold"})
    void forbidsEitherPayoutPropertyForNonCreditors(String field) {
        var body = valid();
        body.put("is_creditor", false);
        body.remove("awaiting_payout");
        body.remove("payment_hold");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        body.putNull(field);
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"-0.01", "0.001"})
    void rejectsNegativeAndFractionalCentPayout(String value) {
        var body = valid();
        body.put("awaiting_payout", new BigDecimal(value));
        rejects(body);
    }

    @Test
    void acceptsZeroPayoutAndEitherStoredHoldValue() {
        var body = valid();
        body.put("awaiting_payout", BigDecimal.ZERO);
        body.put("payment_hold", true);
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        body.put("payment_hold", false);
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
    }

    @Test
    void acceptsOrganisationNameAndForbidsMixedOrMissingBranches() {
        var body = valid();
        var party = (ObjectNode) body.path("party_details");
        party.put("organisation", true);
        rejects(body);
        party.remove("individual_details");
        rejects(body);
        party.putObject("organisation_details").put("organisation_name", "Synthetic organisation");
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        ((ObjectNode) party.path("organisation_details")).put("foreign_authority_reference", "SYNTHETIC");
        rejects(body);
        ((ObjectNode) party.path("organisation_details")).remove("foreign_authority_reference");
        party.putObject("individual_details").put("forenames", "Synthetic").put("surname", "Applicant");
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"party_id", "address", "contact_details", "bank_account_type",
        "uk_bank_details", "non_uk_bank_details", "aliases"})
    void rejectsNonNamePartyProperties(String field) {
        var body = valid();
        ((ObjectNode) body.path("party_details")).put(field, "SYNTHETIC");
        rejects(body);
    }

    @ParameterizedTest
    @ValueSource(strings = {"date_of_birth", "age", "restrict_personal_information", "restriction_reason"})
    void rejectsNonNameIndividualProperties(String field) {
        var body = valid();
        ((ObjectNode) body.at("/party_details/individual_details")).put(field, "SYNTHETIC");
        rejects(body);
    }

    @Test
    void rejectsInvalidVersionBusinessUnitAndNullRequiredValues() {
        var body = valid();
        body.put("version", -1);
        rejects(body);
        body.put("version", 0);
        body.put("business_unit_id", 32768);
        rejects(body);
        body.put("business_unit_id", 0);
        rejects(body);
        body.put("business_unit_id", 44);
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        body.putNull("party_details");
        rejects(body);
    }

    @Test
    void boundsVersionToTheGeneratedSignedLongType() {
        var body = valid();
        body.put("version", Long.MAX_VALUE);
        assertThatCode(() -> validate(body)).doesNotThrowAnyException();
        body.put("version", BigInteger.valueOf(Long.MAX_VALUE).add(BigInteger.ONE));
        rejects(body);
    }

    @Test
    void generatedNonCreditorResponseOmitsAbsentFieldsAndPreservesIdentifierTypes() {
        var body = valid();
        body.put("is_creditor", false);
        body.remove("awaiting_payout");
        body.remove("payment_hold");
        var response = JSON.treeToValue(body, ApplicantAccountHeaderSummaryResponse.class);
        ObjectNode serialized = JSON.valueToTree(response);
        assertThatCode(() -> validate(serialized)).doesNotThrowAnyException();
        assertThat(serialized.has("awaiting_payout")).isFalse();
        assertThat(serialized.has("payment_hold")).isFalse();
        assertThat(serialized.at("/party_details/organisation_details").isMissingNode()).isTrue();
        assertThat(serialized.at("/party_details/individual_details/title").isMissingNode()).isTrue();
        assertThat(response.getApplicantAccountId()).isEqualTo("101");
        assertThat(response.getApplicantAccountPartyId()).isEqualTo("301");
        assertThat(response.getPartyId()).isEqualTo("401");
        assertThat(response.getBusinessUnitId()).isEqualTo((short) 44);
        assertThat(response.getVersion()).isEqualTo(7L);
    }

    @Test
    void generatedCreditorResponsePreservesDecimalPayoutAndStoredHold() {
        var body = valid();
        body.put("payment_hold", true);
        var response = JSON.treeToValue(body, ApplicantAccountHeaderSummaryResponse.class);
        ObjectNode serialized = JSON.valueToTree(response);
        assertThatCode(() -> validate(serialized)).doesNotThrowAnyException();
        assertThat(response.getAwaitingPayout()).isEqualByComparingTo("12.75");
        assertThat(response.getPaymentHold()).isTrue();
    }

    private static void rejects(ObjectNode body) {
        assertThatThrownBy(() -> validate(body)).isInstanceOf(OpalApiException.class);
    }

    private static void validate(ObjectNode body) {
        schemas.validate("ApplicantAccountHeaderSummaryResponse", JSON.writeValueAsBytes(body));
    }

    private static ObjectNode valid() {
        return (ObjectNode) JSON.readTree("""
            {"applicant_account_id":"101","respondent_account_id":"201",
             "applicant_account_party_id":"301","party_id":"401","account_number":"SYNTHETIC101",
             "business_unit_id":44,"version":7,"is_creditor":true,"has_outstanding_case_hearing":false,
             "awaiting_payout":12.75,"payment_hold":false,
             "account_status_reference":{"account_status_code":"L","account_status_display_name":"Live"},
             "party_details":{"organisation":false,"individual_details":{
               "forenames":"Synthetic","surname":"Applicant"}}}
            """);
    }
}
