package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.ColumnTransformer;
import org.hibernate.annotations.DynamicUpdate;

/** Shared account mapping; repositories advance its version explicitly after amendment history is recorded. */
@Entity
@Table(name = "respondent_accounts", schema = "public")
@DynamicUpdate
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RespondentAccountEntity {

    @Id
    @Column(name = "respondent_account_id", nullable = false)
    private Long respondentAccountId;

    @Column(name = "business_unit_id", nullable = false, insertable = false, updatable = false)
    private Short businessUnitId;

    // PUT writes these links through the repository; the version update refreshes the managed account afterwards.
    @Column(name = "debtor_detail_id", insertable = false, updatable = false)
    private Long debtorDetailId;

    @Column(name = "third_party_contact_id", insertable = false, updatable = false)
    private Long thirdPartyContactId;

    // No @Version: business values must flush before audit finalisation, then the repository advances this once.
    @Column(name = "version_number", nullable = false, insertable = false, updatable = false)
    private Long versionNumber;

    @Setter
    @Column(name = "casefile_type", columnDefinition = "public.t_casefile_type_enum")
    @ColumnTransformer(write = "?::public.t_casefile_type_enum")
    private String casefileType;

    @Setter
    @Column(name = "account_comment")
    private String accountComment;

    @Setter
    @Column(name = "remo_reference", length = 20)
    private String remoReference;

    @Setter
    @Column(name = "ca_reference", length = 50)
    private String caReference;
}
