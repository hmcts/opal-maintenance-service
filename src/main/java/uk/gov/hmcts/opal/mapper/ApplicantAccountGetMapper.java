package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.ReportingPolicy;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import uk.gov.hmcts.opal.entity.ApplicantAliasEntity;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantPartyEntity;
import uk.gov.hmcts.opal.entity.ApplicantThirdPartyEntity;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAccountParty;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAddress;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountAlias;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountGetResponse;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountIndividualDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountOrganisationDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountPartyDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountThirdPartyDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountContactDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountNonUkBankDetails;
import uk.gov.hmcts.opal.generated.model.ApplicantAccountUkBankDetails;

import java.time.LocalDate;
import java.time.Period;
import java.util.List;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface ApplicantAccountGetMapper {

    @Mapping(target = "dateOfBirth", source = "birthDate")
    @Mapping(target = "age", ignore = true)
    ApplicantAccountIndividualDetails individual(ApplicantPartyEntity party);

    ApplicantAccountOrganisationDetails organisation(ApplicantPartyEntity party);

    ApplicantAccountAddress address(ApplicantPartyEntity party);

    ApplicantAccountAddress address(ApplicantThirdPartyEntity contact);

    @Mapping(target = "primaryEmailAddress", source = "email1")
    @Mapping(target = "secondaryEmailAddress", source = "email2")
    ApplicantAccountContactDetails contact(ApplicantPartyEntity party);

    @Mapping(target = "aliasId", source = "id")
    ApplicantAccountAlias alias(ApplicantAliasEntity alias);

    @Mapping(target = "thirdPartyContactId", source = "id")
    @Mapping(target = "address", source = ".")
    ApplicantAccountThirdPartyDetails thirdParty(ApplicantThirdPartyEntity contact);

    default ApplicantAccountGetResponse toResponse(
        ApplicantCreditorEntity account, Long respondentId, Long relationshipId,
        List<ApplicantAliasEntity> aliases, boolean bankingAllowed, JsonMapper json, LocalDate today
    ) {
        ApplicantPartyEntity party = account.getParty();
        boolean isOrganisation = Boolean.TRUE.equals(party.getOrganisation());
        ApplicantAccountPartyDetails details = new ApplicantAccountPartyDetails().organisation(isOrganisation);
        ApplicantAccountAccountParty applicant = new ApplicantAccountAccountParty()
            .applicantAccountId(account.getId().toString())
            .applicantAccountPartyId(relationshipId.toString()).partyId(party.getId().toString())
            .accountNumber(account.getAccountNumber())
            .applicantPartyType(ApplicantAccountAccountParty.ApplicantPartyTypeEnum.APPLICANT)
            .partyDetails(details).address(address(party)).contactDetails(contact(party));
        if (isOrganisation) {
            details.setOrganisationDetails(organisation(party));
        } else {
            ApplicantAccountIndividualDetails individual = individual(party);
            if (party.getBirthDate() != null && !party.getBirthDate().isAfter(today)) {
                individual.setAge(Integer.toString(Period.between(party.getBirthDate(), today).getYears()));
            }
            if (!Boolean.TRUE.equals(party.getRestrictPersonalInformation())) {
                individual.setRestrictionReason(null);
            }
            details.setIndividualDetails(individual);
            applicant.setAliases(aliases.stream().map(this::alias).toList());
            applicant.setThirdPartyDetails(thirdParty(account.getThirdParty()));
        }
        if (bankingAllowed) {
            banking(applicant, account, json);
        }
        return new ApplicantAccountGetResponse().respondentAccountId(respondentId.toString())
            .applicantAccountParty(applicant).version(account.getVersionNumber());
    }

    private void banking(ApplicantAccountAccountParty target, ApplicantCreditorEntity account, JsonMapper json) {
        JsonNode nonUk;
        try {
            nonUk = account.getNonUkBankDetail() == null ? null : json.readTree(account.getNonUkBankDetail());
            if (nonUk != null && !nonUk.isNull() && !nonUk.isObject()) {
                throw new IllegalStateException("Invalid stored Applicant banking data");
            }
            if (nonUk != null && nonUk.isObject()
                && nonUk.properties().stream().anyMatch(entry -> populated(entry.getValue()))) {
                target.setBankAccountType(ApplicantAccountAccountParty.BankAccountTypeEnum.fromValue("Non-UK Bank"));
                target.setNonUkBankDetails(json.treeToValue(nonUk, ApplicantAccountNonUkBankDetails.class));
                return;
            }
        } catch (RuntimeException exception) {
            // Stored bank values and parser diagnostics must never escape into responses or logs.
            throw new IllegalStateException("Invalid stored Applicant banking data");
        }
        if (hasText(account.getBankAccountName()) || hasText(account.getBankSortCode())
            || hasText(account.getBankAccountNumber()) || hasText(account.getBankAccountReference())) {
            target.setBankAccountType(ApplicantAccountAccountParty.BankAccountTypeEnum.fromValue("UK Bank"));
            target.setUkBankDetails(new ApplicantAccountUkBankDetails().accountName(account.getBankAccountName())
                .sortCode(account.getBankSortCode()).accountNumber(account.getBankAccountNumber())
                .paymentReference(account.getBankAccountReference()));
        } else {
            target.setBankAccountType(ApplicantAccountAccountParty.BankAccountTypeEnum
                .fromValue("None or not applicable"));
        }
    }

    private static boolean populated(JsonNode value) {
        return value != null && !value.isNull() && (!value.isString() || hasText(value.asString()));
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
