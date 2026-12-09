package uk.gov.hmcts.opal.dto;

import uk.gov.hmcts.opal.entity.ApplicantAliasEntity;
import uk.gov.hmcts.opal.entity.ApplicantCreditorEntity;
import uk.gov.hmcts.opal.entity.ApplicantRelationshipEntity;

import java.util.List;

/** A locked Applicant aggregate. Existing immutable entity mappings remain read projections. */
public record ApplicantAccountUpdateState(ApplicantCreditorEntity account,
                                          ApplicantRelationshipEntity relationship,
                                          List<ApplicantAliasEntity> aliases) {
    public ApplicantAccountUpdateState {
        aliases = List.copyOf(aliases);
    }
}
