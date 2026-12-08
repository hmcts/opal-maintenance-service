package uk.gov.hmcts.opal.repository.extensions;

import uk.gov.hmcts.opal.entity.RespondentAccountEntity;

public interface RespondentAccountWriteOperations {
    int updateAssociatedDetails(Long accountId, Long debtorDetailId, Long thirdPartyContactId);

    long advanceVersion(RespondentAccountEntity lockedAccount, long expectedVersion);

    long advanceVersionIfCurrent(Long accountId, long expectedVersion);
}
