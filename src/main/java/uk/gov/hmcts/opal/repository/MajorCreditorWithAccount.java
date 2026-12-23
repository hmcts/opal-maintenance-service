package uk.gov.hmcts.opal.repository;

import org.jspecify.annotations.Nullable;
import uk.gov.hmcts.opal.entity.MajorCreditorEntity;

public record MajorCreditorWithAccount(
    MajorCreditorEntity majorCreditor,
    @Nullable Long countryId,
    @Nullable String countryName,
    @Nullable Long creditorAccountId,
    @Nullable String accountNumber
) {
}
