package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

@Entity
@Immutable
@Table(name = "creditor_accounts")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ApplicantCreditorEntity {

    @Id
    @Column(name = "creditor_account_id")
    private Long id;

    @Column(name = "business_unit_id")
    private Short businessUnitId;

    @Column(name = "account_number")
    private String accountNumber;

    @Column(name = "version_number")
    private Long versionNumber;

    @Column(name = "bank_account_name")
    private String bankAccountName;

    @Column(name = "bank_sort_code")
    private String bankSortCode;

    @Column(name = "bank_account_number")
    private String bankAccountNumber;

    @Column(name = "bank_account_reference")
    private String bankAccountReference;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "non_uk_bank_detail")
    private String nonUkBankDetail;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "minor_creditor_party_id")
    private ApplicantPartyEntity party;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "third_party_contact_id")
    private ApplicantThirdPartyEntity thirdParty;
}
