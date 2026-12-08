package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnTransformer;

/** An account relationship; changing an Authority choice does not amend its Major Creditor master. */
@Entity
@Table(name = "respondent_account_parties", schema = "public")
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class RespondentAccountAssociationEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "respondent_account_association_seq")
    @SequenceGenerator(name = "respondent_account_association_seq",
        sequenceName = "public.respondent_account_party_id_seq", allocationSize = 1)
    @Column(name = "respondent_account_party_id")
    private Long respondentAccountPartyId;

    @Column(name = "respondent_account_id", nullable = false, updatable = false)
    private Long respondentAccountId;

    @Setter
    @Column(name = "associated_account_id", nullable = false)
    private Long associatedAccountId;

    @Column(name = "association_type", nullable = false, updatable = false,
        columnDefinition = "public.t_association_type_enum")
    @ColumnTransformer(write = "?::public.t_association_type_enum")
    private String associationType;
}
