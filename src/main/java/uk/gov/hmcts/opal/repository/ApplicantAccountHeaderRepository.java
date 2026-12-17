package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.opal.dto.ApplicantAccountHeaderData;

import java.math.BigDecimal;
import java.util.List;

/** Consumes the PO-11806 view; a missing view is a deployment prerequisite failure. */
@Repository
@RequiredArgsConstructor
public class ApplicantAccountHeaderRepository {
    private static final String READ = """
        SELECT v.applicant_account_id,
               v.respondent_account_id,
               v.applicant_account_party_id,
               v.party_id,
               v.account_number,
               v.business_unit_id,
               v.version_number,
               r.account_status::text AS account_status,
               v.organisation,
               v.organisation_name,
               v.title,
               v.forenames,
               v.surname,
               v.is_creditor,
               v.awaiting_payout,
               v.hold_payout,
               c.creditor_account_id IS NOT NULL AS account_exists
        FROM public.respondent_account_parties a
        LEFT JOIN public.creditor_accounts c ON c.creditor_account_id = a.associated_account_id
        LEFT JOIN public.v_applicant_accounts_header v
            ON v.applicant_account_party_id = a.respondent_account_party_id
        LEFT JOIN public.respondent_accounts r ON r.respondent_account_id = a.respondent_account_id
        WHERE a.associated_account_id = :accountId AND a.association_type = 'Applicant'
        """;

    private final EntityManager entityManager;

    public List<ApplicantAccountHeaderData> findByAccountId(Long accountId) {
        List<?> rows = entityManager.createNativeQuery(READ, Tuple.class)
            .setParameter("accountId", accountId).setMaxResults(2).getResultList();
        return rows.stream().map(row -> map((Tuple) row)).toList();
    }

    private ApplicantAccountHeaderData map(Tuple row) {
        return new ApplicantAccountHeaderData(
            row.get("applicant_account_id", Long.class),
            row.get("respondent_account_id", Long.class),
            row.get("applicant_account_party_id", Long.class),
            row.get("party_id", Long.class),
            row.get("account_number", String.class),
            row.get("business_unit_id", Short.class),
            row.get("version_number", Long.class),
            row.get("account_status", String.class),
            row.get("organisation", Boolean.class),
            row.get("organisation_name", String.class),
            row.get("title", String.class),
            row.get("forenames", String.class),
            row.get("surname", String.class),
            row.get("is_creditor", Boolean.class),
            row.get("awaiting_payout", BigDecimal.class),
            row.get("hold_payout", Boolean.class),
            row.get("account_exists", Boolean.class));
    }
}
