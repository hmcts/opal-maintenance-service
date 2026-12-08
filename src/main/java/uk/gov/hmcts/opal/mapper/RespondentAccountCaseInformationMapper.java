package uk.gov.hmcts.opal.mapper;

import org.mapstruct.Mapper;
import org.mapstruct.ReportingPolicy;
import uk.gov.hmcts.opal.generated.model.RespondentAccountAuthoritySummary;
import uk.gov.hmcts.opal.generated.model.RespondentAccountUpdateResponse;
import uk.gov.hmcts.opal.repository.RespondentAccountCaseInformationProjection;

/** Converts database snapshots to the selected editor's JSON representation. */
@Mapper(componentModel = "spring", unmappedTargetPolicy = ReportingPolicy.ERROR)
public abstract class RespondentAccountCaseInformationMapper {
    public RespondentAccountUpdateResponse toCaseTypeResponse(RespondentAccountCaseInformationProjection row) {
        return response(row).caseType(RespondentAccountUpdateResponse.CaseTypeEnum.fromValue(row.getCasefileType()));
    }

    public RespondentAccountUpdateResponse toCommentResponse(RespondentAccountCaseInformationProjection row) {
        return response(row).accountComment(row.getAccountComment() == null ? "" : row.getAccountComment());
    }

    public RespondentAccountUpdateResponse toAuthorityResponse(RespondentAccountCaseInformationProjection row) {
        var authority = new RespondentAccountAuthoritySummary()
            .centralAuthorityId(row.getCentralAuthorityId() == null ? null : row.getCentralAuthorityId().toString())
            .centralAuthorityName(row.getCentralAuthorityName())
            .remoReference(emptyToNull(row.getRemoReference())).caReference(emptyToNull(row.getCaReference()));
        return response(row).authority(authority);
    }

    private static RespondentAccountUpdateResponse response(RespondentAccountCaseInformationProjection row) {
        // Decimal strings preserve PostgreSQL BIGINT precision in browser JSON clients.
        return new RespondentAccountUpdateResponse().respondentAccountId(row.getRespondentAccountId().toString())
            .versionNumber(row.getVersionNumber().toString());
    }

    private static String emptyToNull(String value) {
        return value == null || value.isEmpty() ? null : value;
    }
}
