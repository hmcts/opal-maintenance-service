package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Existing account identity used by read repositories; header values come from their view projection. */
@Entity
@Table(name = "creditor_accounts", schema = "public")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CreditorAccountEntity {

    @Id
    @Column(name = "creditor_account_id", nullable = false)
    private Long creditorAccountId;
}
