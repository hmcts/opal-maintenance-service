package uk.gov.hmcts.opal.support;

import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateAddress;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateBankAccount;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateIndividual;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateNonUkBank;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateOrganisation;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdatePartyDetails;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateRequest;
import uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateUkBank;

import static uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateBankAccount.BankAccountTypeEnum.NON_UK_BANK;
import static uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateBankAccount.BankAccountTypeEnum.NONE_OR_NOT_APPLICABLE;
import static uk.gov.hmcts.opal.generated.model.MinorCreditorAccountUpdateBankAccount.BankAccountTypeEnum.UK_BANK;

/** Complete authored requests matching the independent synthetic SQL fixture. */
public final class MinorCreditorAccountUpdateRequests {

    private MinorCreditorAccountUpdateRequests() {
    }

    public static MinorCreditorAccountUpdateRequest forAccount(long accountId) {
        boolean organisation = accountId == 957002 || accountId == 957005;
        String[] names = accountId == 9007199254751993L ? new String[] {"Ms", "Emily", "Brown"}
            : switch ((int) accountId) {
            case 957003 -> new String[] {"Mr", "Thomas James", "Hughes"};
            case 957004 -> new String[] {"Ms", "Alice", "Turner"};
            case 957006 -> new String[] {"Mr", "Daniel", "Hayes"};
            case 957007 -> new String[] {"Ms", "Tara", "Evans"};
            case 957008 -> new String[] {"Mr", "David", "Lewis"};
            case 957009 -> new String[] {"Mr", "Oliver", "Hughes"};
            default -> new String[] {"Ms", "Sarah Louise", "Bennett"};
        };
        long partyId = accountId == 9007199254751993L ? 9007199254751995L : accountId + 100;
        var party = new MinorCreditorAccountUpdatePartyDetails().organisation(organisation)
            .individualDetails(organisation ? null : new MinorCreditorAccountUpdateIndividual()
                .title(names[0]).forenames(names[1]).surname(names[2]))
            .organisationDetails(organisation ? new MinorCreditorAccountUpdateOrganisation().organisationName(
                accountId == 957002 ? "Willow Support Trust" : "Westbrook Family Support") : null);
        var address = new MinorCreditorAccountUpdateAddress().addressLine1("24 Willow Road").addressLine2(null)
            .addressLine3("Worcester").addressLine4(null).addressLine5(null).postcode("WR1 2AB").countryId("957021");
        var banking = accountId == 957002 ? nonUkBank() : accountId == 957003 ? noBank() : ukBank();
        return new MinorCreditorAccountUpdateRequest().minorCreditorDetails(new MinorCreditorAccountUpdateDetails()
            .partyId(Long.toString(partyId)).partyDetails(party).addressDetails(address).bankAccountDetails(banking));
    }

    public static MinorCreditorAccountUpdateBankAccount ukBank() {
        return new MinorCreditorAccountUpdateBankAccount().bankAccountType(UK_BANK).nonUkBankDetails(null)
            .ukBankDetails(new MinorCreditorAccountUpdateUkBank().accountName("Sarah Bennett").sortCode("112233")
                .accountNumber("12345678").paymentReference("MAINTENANCE"));
    }

    public static MinorCreditorAccountUpdateBankAccount nonUkBank() {
        return new MinorCreditorAccountUpdateBankAccount().bankAccountType(NON_UK_BANK).ukBankDetails(null)
            .nonUkBankDetails(new MinorCreditorAccountUpdateNonUkBank().accountName("Willow Trust")
                .paymentReference("SUPPORT").bicOrSwiftCode("ABCDEFGH").iban("FR761234567890")
                .bankName("Banque Exemple").branchCodeOrSortCode("1234").accountNumber("123456789012"));
    }

    public static MinorCreditorAccountUpdateBankAccount noBank() {
        return new MinorCreditorAccountUpdateBankAccount().bankAccountType(NONE_OR_NOT_APPLICABLE)
            .ukBankDetails(null).nonUkBankDetails(null);
    }
}
