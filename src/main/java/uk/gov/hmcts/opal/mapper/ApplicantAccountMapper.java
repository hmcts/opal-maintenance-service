package uk.gov.hmcts.opal.mapper;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import uk.gov.hmcts.opal.dto.ApplicantAccountData;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.validator.OpenApiSchemaValidator;

import java.time.Clock;
import java.time.LocalDate;
import java.time.Period;
import java.util.List;

/** Explicit allowlist mapping from stored rows to the entitled live-account projection. */
@Component
@RequiredArgsConstructor
public class ApplicantAccountMapper {

    private static final List<String> NON_UK_FIELDS = List.of("account_name", "payment_reference", "bic_or_swift_code",
        "iban", "bank_name", "branch_code_or_sort_code", "account_number");

    private final ObjectMapper json;
    private final Clock clock;
    private final OpenApiSchemaValidator validator;

    public ApplicantAccountGetResponse toResponse(ApplicantAccountData data, boolean bankingPermitted) {
        try {
            ObjectNode response = representation(data, bankingPermitted);
            validator.validate("ApplicantAccountGetResponse", json.writeValueAsBytes(response));
            return json.treeToValue(response, ApplicantAccountGetResponse.class);
        } catch (RuntimeException exception) {
            // Neither stored values nor parser/validator diagnostics may escape to logs or error responses.
            throw new IllegalStateException("Invalid Applicant account representation");
        }
    }

    private ObjectNode representation(ApplicantAccountData data, boolean bankingPermitted) {
        final JsonNode source = data.party();
        JsonNode account = data.account();
        ObjectNode response = json.createObjectNode();
        response.put("respondent_account_id", data.respondentAccountId().toString());
        ObjectNode applicant = response.putObject("applicant_account_party");
        applicant.put("applicant_account_party_id", data.relationshipId().toString());
        identifier(applicant, "applicant_account_id", account, "creditor_account_id");
        identifier(applicant, "party_id", source, "party_id");
        copy(applicant, "applicant_account_number", account, "account_number");
        applicant.put("applicant_party_type", "Applicant");
        ObjectNode party = applicant.putObject("party_details");
        identifier(party, "party_id", source, "party_id");
        boolean organisation = source.path("organisation").asBoolean(false);
        party.put("organisation", organisation);
        if (organisation) {
            ObjectNode details = party.putObject("organisation_details");
            copyFields(details, source, List.of("organisation_name", "foreign_authority_reference"));
        } else {
            individual(party.putObject("individual_details"), source, data.aliases());
            if (data.thirdParty().isObject()) {
                thirdParty(applicant.putObject("third_party_details"), data.thirdParty());
            }
        }
        address(applicant.putObject("address"), source, "country_id");
        ObjectNode contact = json.createObjectNode();
        copy(contact, "primary_email_address", source, "email_1");
        copy(contact, "secondary_email_address", source, "email_2");
        copy(contact, "main_telephone_number", source,
            source.has("main_telephone_number") ? "main_telephone_number" : "telephone_home");
        copy(contact, "other_telephone_number", source,
            source.has("other_telephone_number") ? "other_telephone_number" : "telephone_mobile");
        if (!contact.isEmpty()) {
            applicant.set("contact_details", contact);
        }
        if (bankingPermitted) {
            banking(applicant.putObject("bank_account_type"), account);
        }
        return response;
    }

    private void individual(ObjectNode target, JsonNode source, JsonNode aliases) {
        copyFields(target, source, List.of("title", "forenames", "surname", "restrict_personal_information"));
        if (source.path("restrict_personal_information").asBoolean(false)) {
            copy(target, "restriction_reason", source, "restriction_reason");
        }
        if (source.hasNonNull("birth_date")) {
            LocalDate birthDate = LocalDate.parse(source.get("birth_date").asString());
            if (birthDate.isAfter(LocalDate.now(clock))) {
                throw new IllegalStateException("Invalid date of birth");
            }
            target.put("date_of_birth", birthDate.toString());
            target.put("age", Integer.toString(Period.between(birthDate, LocalDate.now(clock)).getYears()));
        }
        if (!aliases.isEmpty()) {
            var items = target.putArray("aliases");
            for (JsonNode alias : aliases) {
                ObjectNode item = items.addObject();
                identifier(item, "alias_id", alias, "alias_id");
                copyFields(item, alias, List.of("sequence_number", "forenames", "surname"));
            }
        }
    }

    private void thirdParty(ObjectNode target, JsonNode source) {
        copy(target, "third_party_name", source, "name_organisation");
        copy(target, "third_party_relationship", source, "relationship");
        copy(target, "third_party_reference", source, "reference");
        address(target.putObject("third_party_address"), source, "country");
    }

    private void address(ObjectNode target, JsonNode source, String countryField) {
        copyFields(target, source, List.of("address_line_1", "address_line_2", "address_line_3", "address_line_4",
            "address_line_5", "postcode"));
        identifier(target, "country", source, countryField);
    }

    private void banking(ObjectNode target, JsonNode account) {
        JsonNode nonUk = account.path("non_uk_bank_detail");
        if (!nonUk.isNull() && !nonUk.isMissingNode() && !nonUk.isObject()) {
            throw new IllegalStateException("Invalid stored banking");
        }
        if (NON_UK_FIELDS.stream().anyMatch(field -> populated(nonUk, field))) {
            target.put("bank_account_type", "Non-UK Bank");
            copyFields(target.putObject("non_uk_bank_details"), nonUk, NON_UK_FIELDS);
        } else if (List.of("bank_account_name", "bank_sort_code", "bank_account_number", "bank_account_reference")
            .stream().anyMatch(field -> populated(account, field))) {
            target.put("bank_account_type", "UK Bank");
            ObjectNode uk = target.putObject("uk_bank_details");
            copy(uk, "account_name", account, "bank_account_name");
            copy(uk, "sort_code", account, "bank_sort_code");
            copy(uk, "account_number", account, "bank_account_number");
            copy(uk, "payment_reference", account, "bank_account_reference");
        } else {
            target.put("bank_account_type", "None or not applicable");
        }
    }

    private boolean populated(JsonNode source, String field) {
        return source.hasNonNull(field) && !source.get(field).asString().isBlank();
    }

    private void copyFields(ObjectNode target, JsonNode source, List<String> fields) {
        fields.forEach(field -> copy(target, field, source, field));
    }

    private void copy(ObjectNode target, String name, JsonNode source, String field) {
        if (source.hasNonNull(field)) {
            target.set(name, source.get(field).deepCopy());
        }
    }

    private void identifier(ObjectNode target, String name, JsonNode source, String field) {
        if (source.hasNonNull(field)) {
            target.put(name, source.get(field).asString());
        }
    }
}
