package uk.gov.hmcts.opal.repository;

import java.math.BigDecimal;
import java.time.LocalDateTime;

public interface RespondentAccountHeaderProjection {

    Long getRespondentAccountId();

    Long getRespondentAccountPartyId();

    Long getPartyId();

    Long getVersionNumber();

    Short getBusinessUnitId();

    String getBusinessUnitCode();

    String getBusinessUnitName();

    String getAccountNumber();

    String getCasefileType();

    String getAccountStatus();

    String getRespondentTitle();

    String getRespondentForenames();

    String getRespondentSurname();

    BigDecimal getAccountBalance();

    BigDecimal getTotalArrears();

    LocalDateTime getDateArrearsLastUpdated();
}
