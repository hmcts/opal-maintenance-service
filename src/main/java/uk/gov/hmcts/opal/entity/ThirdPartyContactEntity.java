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
@Table(name = "third_party_contact", schema = "public")
@Getter
@Setter
@NoArgsConstructor
public class ThirdPartyContactEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "third_party_contact_generator")
    @SequenceGenerator(name = "third_party_contact_generator",
        sequenceName = "public.third_party_contact_id_seq", allocationSize = 1)
    @Column(name = "third_party_contact_id", nullable = false)
    private Long thirdPartyContactId;

    @Column(name = "name_organisation", length = 40)
    private String nameOrganisation;

    @Column(name = "relationship", length = 40)
    private String relationship;

    @Column(name = "reference", length = 40)
    private String reference;

    @Column(name = "address_line_1", length = 35)
    private String addressLine1;

    @Column(name = "address_line_2", length = 35)
    private String addressLine2;

    @Column(name = "address_line_3", length = 35)
    private String addressLine3;

    @Column(name = "address_line_4", length = 35)
    private String addressLine4;

    @Column(name = "address_line_5", length = 35)
    private String addressLine5;

    @Column(name = "postcode", length = 10)
    private String postcode;

    @Column(name = "country")
    private Long countryId;
}
