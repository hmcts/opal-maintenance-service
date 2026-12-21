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

import java.time.LocalDate;
import java.time.LocalDateTime;

@Entity
@Table(name = "parties", schema = "public")
@Getter
@Setter
@NoArgsConstructor
public class PartyEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "party_generator")
    @SequenceGenerator(name = "party_generator", sequenceName = "public.party_id_seq", allocationSize = 1)
    @Column(name = "party_id", nullable = false)
    private Long partyId;

    @Column(name = "organisation")
    private Boolean organisation;

    @Column(name = "organisation_name", length = 80)
    private String organisationName;

    @Column(name = "title", length = 20)
    private String title;

    @Column(name = "forenames", length = 50)
    private String forenames;

    @Column(name = "surname", length = 50)
    private String surname;

    @Column(name = "birth_date")
    private LocalDate dateOfBirth;

    @Column(name = "national_insurance_number", length = 10)
    private String nationalInsuranceNumber;

    @Column(name = "restrict_personal_information")
    private Boolean restrictPersonalInformation;

    @Column(name = "restriction_reason")
    private String restrictionReason;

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

    @Column(name = "country_id")
    private Long countryId;

    @Column(name = "email_1", length = 80)
    private String primaryEmailAddress;

    @Column(name = "email_2", length = 80)
    private String secondaryEmailAddress;

    @Column(name = "main_telephone_number", length = 35)
    private String mainTelephoneNumber;

    @Column(name = "other_telephone_number", length = 35)
    private String otherTelephoneNumber;

    @Column(name = "last_changed_date")
    private LocalDateTime lastChangedDate;
}
