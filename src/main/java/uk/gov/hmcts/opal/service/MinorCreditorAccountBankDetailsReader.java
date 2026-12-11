package uk.gov.hmcts.opal.service;

import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import uk.gov.hmcts.opal.dto.MinorCreditorAccountBankDetails;
import uk.gov.hmcts.opal.repository.MinorCreditorAccountDetailsProjection;

import java.util.Objects;
import java.util.stream.Stream;

import static uk.gov.hmcts.opal.dto.MinorCreditorAccountBankDetails.Type.NONE_OR_NOT_APPLICABLE;
import static uk.gov.hmcts.opal.dto.MinorCreditorAccountBankDetails.Type.NON_UK_BANK;
import static uk.gov.hmcts.opal.dto.MinorCreditorAccountBankDetails.Type.UK_BANK;

/** Derives the stored banking branch and prepares only the nested values authorised for this response. */
@Component
@RequiredArgsConstructor
public class MinorCreditorAccountBankDetailsReader {

    private final ObjectMapper json;

    public MinorCreditorAccountBankDetails read(MinorCreditorAccountDetailsProjection row, boolean includeDetails) {
        var nonUk = storedNonUk(row.getNonUkBankDetail());
        if (nonUk != null && !nonUk.isNull() && !(nonUk.isObject() && nonUk.isEmpty())) {
            // Non-UK storage takes precedence over legacy UK values. Hidden fields are not converted.
            return new MinorCreditorAccountBankDetails(NON_UK_BANK, null, includeDetails ? nonUkFields(nonUk) : null);
        }
        if (Stream.of(row.getBankAccountName(), row.getBankSortCode(), row.getBankAccountNumber(),
            row.getBankAccountReference()).anyMatch(Objects::nonNull)) {
            var uk = includeDetails ? new MinorCreditorAccountBankDetails.Uk(row.getBankAccountName(),
                row.getBankSortCode(), row.getBankAccountNumber(), row.getBankAccountReference()) : null;
            return new MinorCreditorAccountBankDetails(UK_BANK, uk, null);
        }
        return new MinorCreditorAccountBankDetails(NONE_OR_NOT_APPLICABLE, null, null);
    }

    private JsonNode storedNonUk(String stored) {
        try {
            return stored == null ? null : json.readTree(stored);
        } catch (JacksonException exception) {
            // Parser messages and their causes can contain stored bank values.
            throw invalidBankDetails();
        }
    }

    private static MinorCreditorAccountBankDetails.NonUk nonUkFields(JsonNode stored) {
        if (!stored.isObject()) {
            throw invalidBankDetails();
        }
        // Missing required strings remain null so the final response schema enforces completeness once.
        return new MinorCreditorAccountBankDetails.NonUk(text(stored, "account_name"),
            text(stored, "payment_reference"), text(stored, "bic_or_swift_code"), text(stored, "iban"),
            text(stored, "bank_name"), text(stored, "branch_code_or_sort_code"), text(stored, "account_number"));
    }

    private static String text(JsonNode stored, String field) {
        var value = stored.get(field);
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw invalidBankDetails();
        }
        return value.asString();
    }

    private static IllegalStateException invalidBankDetails() {
        return new IllegalStateException("Invalid Minor Creditor bank details");
    }
}
