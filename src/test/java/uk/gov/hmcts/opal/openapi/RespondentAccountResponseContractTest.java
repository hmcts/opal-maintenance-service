package uk.gov.hmcts.opal.openapi;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.openapitools.jackson.nullable.JsonNullableJackson3Module;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.projection.SpelAwareProxyProjectionFactory;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.common.exception.OpalApiException;
import uk.gov.hmcts.opal.mapper.RespondentAccountSummaryMapperImpl;
import uk.gov.hmcts.opal.repository.RespondentAccountSummaryProjection;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.Map;

import static java.util.Map.entry;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RespondentAccountResponseContractTest {

    private static final String SCHEMA = "RespondentAccountAtAGlanceResponse";
    private static final JsonMapper JSON = JsonMapper.builder().addModule(new JsonNullableJackson3Module()).build();
    private static OpenApiSchemaValidator validator;

    @BeforeAll
    static void loadPackagedSchema() throws IOException {
        validator = new OpenApiSchemaValidator(new PathMatchingResourcePatternResolver()
            .getResources("classpath*:openapi-bundled.yaml"));
    }

    @Test
    void generatedResponseSatisfiesThePackagedContractWithOptionalValuesAbsent() {
        var response = response();
        assertThatCode(() -> validate(response)).doesNotThrowAnyException();
    }

    @Test
    void contractRejectsAnEnforcementObjectAndApplicantAddress() {
        var enforcement = response();
        enforcement.putObject("enforcement_status_summary");
        assertThatThrownBy(() -> validate(enforcement)).isInstanceOf(OpalApiException.class);

        var applicantAddress = response();
        ((ObjectNode) applicantAddress.get("applicant_account_party")).putObject("address");
        assertThatThrownBy(() -> validate(applicantAddress)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void contractRejectsApplicantContactDetails(boolean organisation) {
        var value = response();
        var applicant = (ObjectNode) value.get("applicant_account_party");
        if (organisation) {
            var party = (ObjectNode) applicant.get("party_details");
            party.put("organisation", true);
            party.remove("individual_details");
            party.putObject("organisation_details").put("organisation_name", "Oakfield Services Ltd");
        }
        applicant.putObject("contact_details").put("primary_email_address", "sarah.turner@example.com");

        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/respondent_account_id", "/address_details/country_id",
        "/applicant_account_party/applicant_account_party_id", "/applicant_account_party/applicant_party_id",
        "/applicant_account_party/applicant_account_id", "/authority/central_authority_id"})
    void contractRejectsNumericIdentifiers(String path) {
        var value = response();
        int separator = path.lastIndexOf('/');
        var parent = (ObjectNode) value.at(path.substring(0, separator));
        parent.put(path.substring(separator + 1), 9007199254740993L);
        if (path.equals("/authority/central_authority_id")) {
            parent.put("central_authority_name", "Synthetic authority");
        }
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/respondent_account_id", "/individual_details",
        "/individual_details/surname", "/address_details", "/address_details/address_line_1",
        "/address_details/country_id", "/applicant_account_party", "/applicant_account_party/applicant_party_id",
        "/applicant_account_party/applicant_account_id", "/applicant_account_party/applicant_account_number",
        "/applicant_account_party/applicant_party_type", "/applicant_account_party/party_details",
        "/applicant_account_party/party_details/organisation",
        "/applicant_account_party/party_details/individual_details",
        "/applicant_account_party/party_details/individual_details/surname"})
    void contractRejectsMissingOrNullMandatoryData(String path) {
        int separator = path.lastIndexOf('/');
        var missing = response();
        ((ObjectNode) missing.at(path.substring(0, separator))).remove(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(missing)).as("missing %s", path).isInstanceOf(OpalApiException.class);

        var explicitNull = response();
        ((ObjectNode) explicitNull.at(path.substring(0, separator))).putNull(path.substring(separator + 1));
        assertThatThrownBy(() -> validate(explicitNull)).as("null %s", path).isInstanceOf(OpalApiException.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/individual_details", "/applicant_account_party/party_details/individual_details"})
    void contractRequiresForenamesPropertyButAcceptsNull(String path) {
        var value = response();
        var individual = (ObjectNode) value.at(path);
        individual.remove("forenames");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);

        individual.putNull("forenames");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @ParameterizedTest
    @ValueSource(strings = {"missing-organisation", "missing-organisation-name", "null-organisation-name",
        "individual-with-organisation-details", "organisation-with-individual-details"})
    void contractRejectsIncompleteOrMismatchedApplicantBranches(String scenario) {
        var value = response();
        var party = (ObjectNode) value.at("/applicant_account_party/party_details");
        switch (scenario) {
            case "missing-organisation" -> {
                party.put("organisation", true);
                party.remove("individual_details");
            }
            case "missing-organisation-name", "null-organisation-name" -> {
                party.put("organisation", true);
                party.remove("individual_details");
                var organisation = party.putObject("organisation_details");
                if (scenario.equals("null-organisation-name")) {
                    organisation.putNull("organisation_name");
                }
            }
            case "individual-with-organisation-details" -> party.putObject("organisation_details")
                .put("organisation_name", "Synthetic organisation");
            case "organisation-with-individual-details" -> {
                party.put("organisation", true);
                party.putObject("organisation_details").put("organisation_name", "Synthetic organisation");
            }
            default -> throw new IllegalArgumentException("Unexpected test case");
        }
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void contractAcceptsAnOrganisationWithoutIndividualOrContactDetails() {
        var value = response();
        var party = (ObjectNode) value.at("/applicant_account_party/party_details");
        party.put("organisation", true);
        party.remove("individual_details");
        party.putObject("organisation_details").put("organisation_name", "Synthetic organisation");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    @Test
    void contractRequiresAuthorityNameOnlyWhenItsIdentifierIsPresent() {
        var missingName = response();
        ((ObjectNode) missingName.get("authority")).put("central_authority_id", "900071");
        assertThatThrownBy(() -> validate(missingName)).isInstanceOf(OpalApiException.class);

        var nullName = response();
        ((ObjectNode) nullName.get("authority")).put("central_authority_id", "900071")
            .putNull("central_authority_name");
        assertThatThrownBy(() -> validate(nullName)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void contractRejectsAnAuthorityNameWithoutItsIdentifier() {
        var value = response();
        ((ObjectNode) value.get("authority")).put("central_authority_name", "Synthetic authority");
        assertThatThrownBy(() -> validate(value)).isInstanceOf(OpalApiException.class);
    }

    @Test
    void contractAcceptsAnAuthorityIdentifierWithItsName() {
        var value = response();
        ((ObjectNode) value.get("authority")).put("central_authority_id", "900071")
            .put("central_authority_name", "Synthetic authority");
        assertThatCode(() -> validate(value)).doesNotThrowAnyException();
    }

    private static ObjectNode response() {
        var projection = new SpelAwareProxyProjectionFactory().createProjection(
            RespondentAccountSummaryProjection.class, Map.ofEntries(
                entry("respondentAccountId", 5000000001L), entry("respondentForenames", "Synthetic"),
                entry("respondentSurname", "Respondent"), entry("respondentAddressLine1", "Synthetic address"),
                entry("respondentCountryId", 900021L), entry("applicantPartyId", 900051L),
                entry("applicantAccountNumber", "SYNTHETIC-APPLICANT"), entry("applicantAccountId", 5000000002L),
                entry("applicantOrganisation", false), entry("applicantForenames", "Synthetic"),
                entry("applicantSurname", "Applicant")));
        var response = new RespondentAccountSummaryMapperImpl().toResponse(projection, LocalDate.of(2026, 11, 24));
        return (ObjectNode) JSON.valueToTree(response);
    }

    private static void validate(ObjectNode value) {
        validator.validate(SCHEMA, value.toString().getBytes(StandardCharsets.UTF_8));
    }
}
