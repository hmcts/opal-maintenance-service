package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.jspecify.annotations.Nullable;

@Entity
@Immutable
@Table(name = "creditor_accounts")
public class CreditorAccountEntity {

    @Id
    @Column(name = "creditor_account_id")
    private Long creditorAccountId;

    @Column(name = "account_number", nullable = false, length = 20)
    private String accountNumber;

    @Column(name = "major_creditor_id")
    private @Nullable Long majorCreditorId;

    @Column(name = "business_unit_id", nullable = false)
    private Short businessUnitId;

    @Enumerated(EnumType.STRING)
    @JdbcTypeCode(SqlTypes.NAMED_ENUM)
    @Column(name = "creditor_account_type", nullable = false, columnDefinition = "public.t_creditor_account_type_enum")
    private CreditorAccountType creditorAccountType;
}
