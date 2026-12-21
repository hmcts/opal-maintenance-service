package uk.gov.hmcts.opal.dto;

/** Stored bank values selected for mapping after the service has decided visibility. */
public record MinorCreditorAccountBankDetails(Type type, Uk uk, NonUk nonUk) {

    public enum Type {
        UK_BANK,
        NON_UK_BANK,
        NONE_OR_NOT_APPLICABLE
    }

    public record Uk(String accountName, String sortCode, String accountNumber, String paymentReference) {
    }

    public record NonUk(String accountName, String paymentReference, String bicOrSwiftCode, String iban,
                        String bankName, String branchCodeOrSortCode, String accountNumber) {
    }
}
