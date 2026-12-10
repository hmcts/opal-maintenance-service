package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.Named;
import org.mapstruct.ReportingPolicy;
import org.openapitools.jackson.nullable.JsonNullable;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderBusinessUnit;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderIndividual;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderPaymentState;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderResponse.CaseTypeEnum;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderStatusReference;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderStatusReference.AccountStatusCodeEnum;
import uk.gov.hmcts.opal.generated.model.RespondentAccountHeaderStatusReference.AccountStatusDisplayNameEnum;
import uk.gov.hmcts.opal.repository.RespondentAccountHeaderProjection;

@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public interface RespondentAccountHeaderMapper {

    // BIGINT IDs use decimal strings at the API boundary so browser JSON parsing cannot round them.
    @Mapping(target = "accountType", constant = "RESPONDENT")
    @Mapping(target = "businessUnit", source = ".", qualifiedByName = "businessUnit")
    @Mapping(target = "caseType", source = "casefileType", qualifiedByName = "caseType")
    @Mapping(target = "accountStatusReference", source = "accountStatus", qualifiedByName = "status")
    @Mapping(target = "individualDetails", source = ".", qualifiedByName = "individual")
    @Mapping(target = "paymentStateSummary", source = ".", qualifiedByName = "paymentState")
    @Mapping(target = "enforcementStatusSummary",
        expression = "java(org.openapitools.jackson.nullable.JsonNullable.of(null))")
    @Mapping(target = "hasOutstandingCaseHearing", constant = "false")
    RespondentAccountHeaderResponse toResponse(RespondentAccountHeaderProjection header);

    @Named("businessUnit")
    RespondentAccountHeaderBusinessUnit businessUnit(RespondentAccountHeaderProjection header);

    @Named("individual")
    @Mapping(target = "title", source = "respondentTitle")
    @Mapping(target = "forenames", source = "respondentForenames")
    @Mapping(target = "surname", source = "respondentSurname")
    RespondentAccountHeaderIndividual individual(RespondentAccountHeaderProjection header);

    @Named("paymentState")
    @Mapping(target = "balance", source = "accountBalance")
    @Mapping(target = "arrears", source = "totalArrears")
    RespondentAccountHeaderPaymentState paymentState(RespondentAccountHeaderProjection header);

    @Named("caseType")
    default JsonNullable<CaseTypeEnum> caseType(String value) {
        if (value == null) {
            return JsonNullable.of(null);
        }
        CaseTypeEnum type = CaseTypeEnum.fromValue(value);
        if (type == null) {
            throw new IllegalStateException("Invalid Respondent case type");
        }
        return JsonNullable.of(type);
    }

    @Named("status")
    default RespondentAccountHeaderStatusReference status(String value) {
        if (value == null) {
            return null;
        }
        return switch (value) {
            case "L" -> new RespondentAccountHeaderStatusReference().accountStatusCode(AccountStatusCodeEnum.L)
                .accountStatusDisplayName(AccountStatusDisplayNameEnum.LIVE);
            case "C" -> new RespondentAccountHeaderStatusReference().accountStatusCode(AccountStatusCodeEnum.C)
                .accountStatusDisplayName(AccountStatusDisplayNameEnum.COMPLETED);
            default -> throw new IllegalStateException("Invalid Respondent account status");
        };
    }
}
