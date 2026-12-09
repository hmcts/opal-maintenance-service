package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "respondent_account_parties")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ApplicantRelationshipEntity {

    @Id
    @Column(name = "respondent_account_party_id")
    private Long id;

    @Column(name = "respondent_account_id")
    private Long respondentAccountId;

    @Column(name = "associated_account_id")
    private Long associatedAccountId;

    @Column(name = "association_type")
    private String associationType;
}
