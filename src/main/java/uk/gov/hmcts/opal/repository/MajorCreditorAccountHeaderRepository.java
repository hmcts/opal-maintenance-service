package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.hibernate.Session;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.opal.dto.MajorCreditorAccountHeaderData;

import java.math.BigDecimal;
import java.util.List;

/** Reads payout from the separately owned view and identity/version/hold from their owning records. */
@Repository
@RequiredArgsConstructor
public class MajorCreditorAccountHeaderRepository {
    private final EntityManager entityManager;

    public List<MajorCreditorAccountHeaderData> findHeaders(Long creditorAccountId) {
        return entityManager.unwrap(Session.class).createNativeQuery("""
            SELECT c.creditor_account_id, c.account_number, c.major_creditor_id, m.name,
                   c.business_unit_id, c.version_number, h.awaiting_payout, c.hold_payout
              FROM public.creditor_accounts c
              JOIN public.major_creditors m ON m.major_creditor_id = c.major_creditor_id
              JOIN public.v_major_creditor_account_header h ON h.creditor_account_id = c.creditor_account_id
             WHERE c.creditor_account_id = :creditorAccountId AND c.creditor_account_type = 'MJ'
            """, Object[].class)
            .setParameter("creditorAccountId", creditorAccountId)
            .setMaxResults(2)
            .getResultList().stream()
            .map(row -> new MajorCreditorAccountHeaderData((Long) row[0], (String) row[1], (Long) row[2],
                (String) row[3], (Short) row[4], (Long) row[5], (BigDecimal) row[6], (Boolean) row[7]))
            .toList();
    }
}
