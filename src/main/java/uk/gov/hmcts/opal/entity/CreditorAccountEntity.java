package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;

/** Shared creditor mapping; the repository advances the governing version after amendment finalisation. */
@Entity
@Table(name = "creditor_accounts", schema = "public")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreditorAccountEntity {

    @Id
    @Column(name = "creditor_account_id", nullable = false)
    private Long creditorAccountId;

    @Column(name = "business_unit_id", nullable = false, insertable = false, updatable = false)
    private Short businessUnitId;

    @Column(name = "creditor_account_type", insertable = false, updatable = false)
    private String creditorAccountType;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "minor_creditor_party_id", insertable = false, updatable = false)
    private PartyEntity minorCreditorParty;

    // This single token covers Party and banking changes; normal dirty checking must not increment it separately.
    @Column(name = "version_number", insertable = false, updatable = false)
    private Long versionNumber;

    @Setter
    @Column(name = "bank_account_name", length = 18)
    private String bankAccountName;

    @Setter
    @Column(name = "bank_sort_code", length = 6)
    private String bankSortCode;

    @Setter
    @Column(name = "bank_account_number", length = 10)
    private String bankAccountNumber;

    @Setter
    @Column(name = "bank_account_reference", length = 18)
    private String bankAccountReference;

    @Setter
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "non_uk_bank_detail", columnDefinition = "json")
    private String nonUkBankDetail;

    @Setter
    @Column(name = "pay_by_bacs", nullable = false)
    private Boolean payByBacs;

    @Setter
    @Column(name = "last_changed_date")
    private LocalDateTime lastChangedDate;
}
