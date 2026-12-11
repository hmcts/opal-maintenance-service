package uk.gov.hmcts.opal.dto;

import java.math.BigDecimal;

/** Stored account identity and the payout projection supplied by the Header view. */
public record MajorCreditorAccountHeaderData(Long creditorAccountId, String accountNumber, Long majorCreditorId,
                                             String majorCreditorName, Short businessUnitId, Long version,
                                             BigDecimal awaitingPayout, Boolean paymentHold) {
}
