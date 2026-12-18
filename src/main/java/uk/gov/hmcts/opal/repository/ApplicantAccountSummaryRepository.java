package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.opal.dto.ApplicantAccountSummaryData;

import java.time.LocalDate;
import java.util.List;

@Repository
@RequiredArgsConstructor
public class ApplicantAccountSummaryRepository {
    private static final String READ = """
        SELECT v.applicant_account_id,
               v.applicant_account_party_id,
               v.party_id,
               v.account_number,
               v.version_number,
               v.pay_by_bacs,
               v.is_creditor,
               v.organisation,
               v.organisation_name,
               v.title,
               v.forenames,
               v.surname,
               v.birth_date,
               v.restrict_personal_information,
               v.address_line_1,
               v.address_line_2,
               v.address_line_3,
               v.address_line_4,
               v.address_line_5,
               v.postcode,
               v.country_id,
               v.respondent_account_id,
               v.respondent_account_number,
               v.respondent_party_id,
               v.respondent_title,
               v.respondent_forenames,
               v.respondent_surname,
               v.respondent_restrict_personal_information
        FROM public.respondent_account_parties a
        LEFT JOIN public.v_applicant_accounts_summary v
            ON v.applicant_account_party_id = a.respondent_account_party_id
        WHERE a.associated_account_id = :accountId AND a.association_type = 'Applicant'
        """;

    private final EntityManager entityManager;

    public List<ApplicantAccountSummaryData> findByAccountId(Long accountId) {
        List<?> rows = entityManager.createNativeQuery(READ, Tuple.class)
            .setParameter("accountId", accountId).setMaxResults(2).getResultList();
        return rows.stream().map(row -> map((Tuple) row)).toList();
    }

    private ApplicantAccountSummaryData map(Tuple row) {
        return new ApplicantAccountSummaryData(
            row.get("applicant_account_id", Long.class),
            row.get("applicant_account_party_id", Long.class),
            row.get("party_id", Long.class),
            row.get("account_number", String.class),
            row.get("version_number", Long.class),
            row.get("pay_by_bacs", Boolean.class),
            row.get("is_creditor", Boolean.class),
            row.get("organisation", Boolean.class),
            row.get("organisation_name", String.class),
            row.get("title", String.class),
            row.get("forenames", String.class),
            row.get("surname", String.class),
            date(row.get("birth_date")),
            row.get("restrict_personal_information", Boolean.class),
            row.get("address_line_1", String.class),
            row.get("address_line_2", String.class),
            row.get("address_line_3", String.class),
            row.get("address_line_4", String.class),
            row.get("address_line_5", String.class),
            row.get("postcode", String.class),
            row.get("country_id", Long.class),
            row.get("respondent_account_id", Long.class),
            row.get("respondent_account_number", String.class),
            row.get("respondent_party_id", Long.class),
            row.get("respondent_title", String.class),
            row.get("respondent_forenames", String.class),
            row.get("respondent_surname", String.class),
            row.get("respondent_restrict_personal_information", Boolean.class));
    }

    private LocalDate date(Object value) {
        if (value == null) {
            return null;
        }
        return value instanceof java.sql.Date date ? date.toLocalDate() : (LocalDate) value;
    }
}
