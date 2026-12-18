package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/** Maps the account root; summary view rows are returned separately as projections. */
@Entity
@Table(name = "respondent_accounts", schema = "public")
@Immutable
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RespondentAccountEntity {

    @Id
    @Column(name = "respondent_account_id", nullable = false)
    private Long respondentAccountId;

    @Column(name = "business_unit_id", nullable = false)
    private Short businessUnitId;

    @Column(name = "debtor_detail_id")
    private Long debtorDetailId;

    @Column(name = "third_party_contact_id")
    private Long thirdPartyContactId;

    @Version
    @Column(name = "version_number", nullable = false)
    private Long versionNumber;
}
