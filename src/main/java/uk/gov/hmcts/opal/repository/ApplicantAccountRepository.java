package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Tuple;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.JsonNode;
import uk.gov.hmcts.opal.dto.ApplicantAccountData;

import java.util.List;

@Repository
@RequiredArgsConstructor
public class ApplicantAccountRepository {

    private static final String READ = """
        SELECT rap.respondent_account_id, rap.respondent_account_party_id,
               CAST(to_jsonb(ca) AS text) AS account_data,
               CAST(to_jsonb(p) AS text) AS party_data,
               CAST(to_jsonb(tpc) AS text) AS contact_data,
               CAST(COALESCE((SELECT jsonb_agg(to_jsonb(a) ORDER BY a.sequence_number, a.alias_id)
                              FROM aliases a WHERE a.party_id = p.party_id), '[]'::jsonb) AS text) AS alias_data
        FROM respondent_account_parties rap
        JOIN creditor_accounts ca ON ca.creditor_account_id = rap.associated_account_id
        LEFT JOIN parties p ON p.party_id = ca.minor_creditor_party_id
        LEFT JOIN third_party_contact tpc ON tpc.third_party_contact_id = ca.third_party_contact_id
        WHERE rap.associated_account_id = :accountId AND rap.association_type = 'Applicant'
        """;

    private final EntityManager entityManager;
    private final ObjectMapper json;

    public List<ApplicantAccountData> findByAccountId(Long accountId) {
        List<?> rows = entityManager.createNativeQuery(READ, Tuple.class)
            .setParameter("accountId", accountId).setMaxResults(2).getResultList();
        return rows.stream().map(row -> data((Tuple) row)).toList();
    }

    private ApplicantAccountData data(Tuple row) {
        try {
            return new ApplicantAccountData(readJson(row, "account_data"),
                readJson(row, "party_data"), readJson(row, "contact_data"), readJson(row, "alias_data"),
                row.get("respondent_account_id", Long.class), row.get("respondent_account_party_id", Long.class));
        } catch (RuntimeException exception) {
            throw new IllegalStateException("Invalid Applicant account projection");
        }
    }

    private JsonNode readJson(Tuple row, String column) {
        String value = row.get(column, String.class);
        return value == null ? json.nullNode() : json.readTree(value);
    }
}
