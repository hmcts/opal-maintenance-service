package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.SequenceGenerator;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Entity
@Table(name = "aliases", schema = "public")
@Getter
@Setter
@NoArgsConstructor
public class AliasEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "alias_generator")
    @SequenceGenerator(name = "alias_generator", sequenceName = "public.alias_id_seq", allocationSize = 1)
    @Column(name = "alias_id", nullable = false)
    private Long aliasId;

    @Column(name = "party_id")
    private Long partyId;

    @Column(name = "sequence_number")
    private Integer sequenceNumber;

    @Column(name = "forenames", length = 50)
    private String forenames;

    @Column(name = "surname", length = 50)
    private String surname;
}
