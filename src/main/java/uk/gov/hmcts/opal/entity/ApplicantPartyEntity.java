package uk.gov.hmcts.opal.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.LocalDate;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

@Entity
@Immutable
@Table(name = "parties")
@Getter
@Builder(toBuilder = true)
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ApplicantPartyEntity {

    @Id
    @Column(name = "party_id")
    private Long id;

    @Column(name = "organisation")
    private Boolean organisation;

    @Column(name = "organisation_name")
    private String organisationName;

    @Column(name = "foreign_authority_reference")
    private String foreignAuthorityReference;

    @Column(name = "surname")
    private String surname;

    @Column(name = "forenames")
    private String forenames;

    @Column(name = "title")
    private String title;

    @Column(name = "birth_date")
    private LocalDate birthDate;

    @Column(name = "address_line_1")
    private String addressLine1;

    @Column(name = "address_line_2")
    private String addressLine2;

    @Column(name = "address_line_3")
    private String addressLine3;

    @Column(name = "address_line_4")
    private String addressLine4;

    @Column(name = "address_line_5")
    private String addressLine5;

    @Column(name = "postcode")
    private String postcode;

    @Column(name = "country_id")
    private Long countryId;

    @Column(name = "email_1")
    private String email1;

    @Column(name = "email_2")
    private String email2;

    @Column(name = "telephone_home")
    private String mainTelephoneNumber;

    @Column(name = "telephone_mobile")
    private String otherTelephoneNumber;

    @Column(name = "restrict_personal_information")
    private Boolean restrictPersonalInformation;

    @Column(name = "restriction_reason")
    private String restrictionReason;
}
