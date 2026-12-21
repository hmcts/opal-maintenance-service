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
@Table(name = "debtor_detail", schema = "public")
@Getter
@Setter
@NoArgsConstructor
public class DebtorDetailEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.SEQUENCE, generator = "debtor_detail_generator")
    @SequenceGenerator(name = "debtor_detail_generator",
        sequenceName = "public.debtor_detail_id_seq", allocationSize = 1)
    @Column(name = "debtor_detail_id", nullable = false)
    private Long debtorDetailId;

    @Column(name = "employer_name", length = 50)
    private String employerName;

    @Column(name = "employee_reference", length = 35)
    private String employeeReference;

    @Column(name = "employer_email", length = 80)
    private String employerEmailAddress;

    @Column(name = "employer_telephone", length = 35)
    private String employerTelephoneNumber;

    @Column(name = "employer_address_line_1", length = 35)
    private String employerAddressLine1;

    @Column(name = "employer_address_line_2", length = 35)
    private String employerAddressLine2;

    @Column(name = "employer_address_line_3", length = 35)
    private String employerAddressLine3;

    @Column(name = "employer_address_line_4", length = 35)
    private String employerAddressLine4;

    @Column(name = "employer_address_line_5", length = 35)
    private String employerAddressLine5;

    @Column(name = "employer_postcode", length = 10)
    private String employerPostcode;

    @Column(name = "employer_country_id")
    private Long employerCountryId;

    @Column(name = "other_personal_information", length = 200)
    private String otherPersonalInformation;
}
