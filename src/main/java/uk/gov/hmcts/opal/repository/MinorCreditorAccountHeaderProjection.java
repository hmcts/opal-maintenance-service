package uk.gov.hmcts.opal.repository;

import java.math.BigDecimal;

public interface MinorCreditorAccountHeaderProjection {

    Long getCreditorAccountId();

    Long getPartyId();

    Long getVersionNumber();

    Short getBusinessUnitId();

    String getBusinessUnitCode();

    String getBusinessUnitName();

    String getAccountNumber();

    Boolean getOrganisation();

    String getTitle();

    String getForenames();

    String getSurname();

    String getOrganisationName();

    Boolean getPaymentHold();

    BigDecimal getAwaitingPayout();
}
