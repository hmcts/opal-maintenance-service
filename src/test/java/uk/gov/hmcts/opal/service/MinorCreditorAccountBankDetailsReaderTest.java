package uk.gov.hmcts.opal.service;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.json.JsonMapper;

import java.util.HashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static uk.gov.hmcts.opal.dto.MinorCreditorAccountBankDetails.Type.NONE_OR_NOT_APPLICABLE;
import static uk.gov.hmcts.opal.dto.MinorCreditorAccountBankDetails.Type.NON_UK_BANK;
import static uk.gov.hmcts.opal.dto.MinorCreditorAccountBankDetails.Type.UK_BANK;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountDetailsFixture.projection;
import static uk.gov.hmcts.opal.support.MinorCreditorAccountDetailsFixture.values;

class MinorCreditorAccountBankDetailsReaderTest {

    private final MinorCreditorAccountBankDetailsReader reader =
        new MinorCreditorAccountBankDetailsReader(JsonMapper.builder().build());

    @ParameterizedTest
    @ValueSource(strings = {"null", "{}", " { } "})
    void nullAndEmptyNonUkStorageDoNotSelectBanking(String stored) {
        var bank = reader.read(projection(Map.of("nonUkBankDetail", stored)), true);
        assertThat(bank.type()).isEqualTo(NONE_OR_NOT_APPLICABLE);
        assertThat(bank.uk()).isNull();
        assertThat(bank.nonUk()).isNull();
    }

    @Test
    void sqlNullAndNoUkValuesSelectNone() {
        assertThat(reader.read(projection(Map.of()), true).type()).isEqualTo(NONE_OR_NOT_APPLICABLE);
    }

    @Test
    void returnsUkValuesOnlyWhenVisible() {
        var row = projection(values());
        var visible = reader.read(row, true);
        assertThat(visible.type()).isEqualTo(UK_BANK);
        assertThat(visible.uk().accountName()).isEqualTo("Helen Carter");
        assertThat(visible.uk().sortCode()).isEqualTo("112233");
        assertThat(visible.uk().accountNumber()).isEqualTo("12345678");
        assertThat(visible.uk().paymentReference()).isEqualTo("MAINTENANCE");
        assertThat(visible.nonUk()).isNull();

        var withheld = reader.read(row, false);
        assertThat(withheld.type()).isEqualTo(UK_BANK);
        assertThat(withheld.uk()).isNull();
        assertThat(withheld.nonUk()).isNull();
    }

    @Test
    void nonUkTakesPrecedenceOverLegacyUkValuesAndPreservesOptionalValues() {
        var values = values();
        values.put("nonUkBankDetail", """
            {"account_name":"Helen Carter","payment_reference":"MAINTENANCE", "iban":"FR123456789",
             "bank_name":"Banque du Rhone","branch_code_or_sort_code":"1234","account_number":"987654321"}
            """);
        var bank = reader.read(projection(values), true);
        assertThat(bank.type()).isEqualTo(NON_UK_BANK);
        assertThat(bank.uk()).isNull();
        assertThat(bank.nonUk().accountName()).isEqualTo("Helen Carter");
        assertThat(bank.nonUk().paymentReference()).isEqualTo("MAINTENANCE");
        assertThat(bank.nonUk().bicOrSwiftCode()).isNull();
        assertThat(bank.nonUk().iban()).isEqualTo("FR123456789");
        assertThat(bank.nonUk().bankName()).isEqualTo("Banque du Rhone");
        assertThat(bank.nonUk().branchCodeOrSortCode()).isEqualTo("1234");
        assertThat(bank.nonUk().accountNumber()).isEqualTo("987654321");
    }

    @ParameterizedTest
    @ValueSource(strings = {"account_name", "payment_reference", "bic_or_swift_code", "iban", "bank_name",
        "branch_code_or_sort_code", "account_number"})
    void hiddenMalformedNonUkFieldsAreNotConvertedOrExposed(String field) {
        var row = projection(Map.of("nonUkBankDetail", "{\"" + field + "\":[\"SYNTHETIC_PRIVATE\"]}"));
        var hidden = reader.read(row, false);
        assertThat(hidden.type()).isEqualTo(NON_UK_BANK);
        assertThat(hidden.uk()).isNull();
        assertThat(hidden.nonUk()).isNull();
        assertThatThrownBy(() -> reader.read(row, true)).isInstanceOf(IllegalStateException.class)
            .hasMessage("Invalid Minor Creditor bank details").hasNoCause();
    }

    @ParameterizedTest
    @ValueSource(strings = {"[\"SYNTHETIC_PRIVATE\"]", "\"SYNTHETIC_PRIVATE\"", "true", "12", "NOT_JSON"})
    void invalidVisibleBankRepresentationFailsWithoutLeakingItsValues(String stored) {
        assertThatThrownBy(() -> reader.read(projection(Map.of("nonUkBankDetail", stored)), true))
            .isInstanceOf(IllegalStateException.class).hasMessage("Invalid Minor Creditor bank details").hasNoCause();
    }

    @ParameterizedTest
    @ValueSource(strings = {"bankAccountName", "bankSortCode", "bankAccountNumber", "bankAccountReference"})
    void partialUkDetailsRemainVisibleForFinalSchemaValidation(String field) {
        var values = new HashMap<String, Object>();
        values.put(field, "SYNTHETIC");
        var bank = reader.read(projection(values), true);
        assertThat(bank.type()).isEqualTo(UK_BANK);
        assertThat(bank.uk()).isNotNull();
    }
}
