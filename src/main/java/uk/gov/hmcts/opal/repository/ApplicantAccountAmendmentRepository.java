package uk.gov.hmcts.opal.repository;

import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** Parameterised JPA native mutations on the same transaction-bound connection as the account read and audit. */
@Repository
@RequiredArgsConstructor
public class ApplicantAccountAmendmentRepository {
    private static final Set<String> PARTY_COLUMNS = Set.of("title", "forenames", "surname", "birth_date",
        "organisation_name", "foreign_authority_reference", "address_line_1", "address_line_2", "address_line_3",
        "address_line_4", "address_line_5", "postcode", "country_id", "email_1", "email_2", "main_telephone_number",
        "other_telephone_number", "restrict_personal_information", "restriction_reason", "last_changed_date");
    private static final Set<String> CONTACT_COLUMNS = Set.of("name_organisation", "relationship", "reference",
        "address_line_1", "address_line_2", "address_line_3", "address_line_4", "address_line_5",
        "postcode", "country");
    private final EntityManager entityManager;

    public record AccountLock(Short businessUnitId, Long version) { }

    public AccountLock lockAccount(long accountId) {
        List<?> rows = entityManager.createNativeQuery("""
            SELECT business_unit_id, version_number FROM public.creditor_accounts
            WHERE creditor_account_id = :id FOR UPDATE
            """).setParameter("id", accountId).getResultList();
        if (rows.isEmpty()) {
            return null;
        }
        Object[] row = (Object[]) rows.getFirst();
        return new AccountLock(((Number) row[0]).shortValue(), row[1] == null ? null : ((Number) row[1]).longValue());
    }

    public void lockGraph(long accountId) {
        entityManager.createNativeQuery("""
            SELECT respondent_account_party_id FROM public.respondent_account_parties
            WHERE associated_account_id = :id AND association_type = 'Applicant' FOR UPDATE
            """).setParameter("id", accountId).getResultList();
        entityManager.createNativeQuery("""
            SELECT p.party_id FROM public.parties p JOIN public.creditor_accounts ca
            ON ca.minor_creditor_party_id = p.party_id WHERE ca.creditor_account_id = :id FOR UPDATE OF p
            """).setParameter("id", accountId).getResultList();
        entityManager.createNativeQuery("""
            SELECT t.third_party_contact_id FROM public.third_party_contact t JOIN public.creditor_accounts ca
            ON ca.third_party_contact_id = t.third_party_contact_id
            WHERE ca.creditor_account_id = :id FOR UPDATE OF t
            """).setParameter("id", accountId).getResultList();
        entityManager.createNativeQuery("""
            SELECT a.alias_id FROM public.aliases a JOIN public.creditor_accounts ca
            ON ca.minor_creditor_party_id = a.party_id WHERE ca.creditor_account_id = :id
            ORDER BY a.alias_id FOR UPDATE OF a
            """).setParameter("id", accountId).getResultList();
    }

    public void updateParty(long partyId, Map<String, Object> values) {
        update("parties", "party_id", partyId, values, PARTY_COLUMNS);
    }

    public boolean partyIsShared(long accountId, long partyId) {
        return (Boolean) entityManager.createNativeQuery("""
            SELECT EXISTS (SELECT 1 FROM public.creditor_accounts
                           WHERE minor_creditor_party_id = :party AND creditor_account_id <> :account)
                OR EXISTS (SELECT 1 FROM public.respondent_account_parties
                           WHERE association_type = 'Respondent' AND associated_account_id = :party)
            """).setParameter("party", partyId).setParameter("account", accountId).getSingleResult();
    }

    public boolean contactIsShared(long accountId, long contactId) {
        return (Boolean) entityManager.createNativeQuery("""
            SELECT EXISTS (SELECT 1 FROM public.creditor_accounts
                           WHERE third_party_contact_id = :contact AND creditor_account_id <> :account)
                OR EXISTS (SELECT 1 FROM public.respondent_accounts WHERE third_party_contact_id = :contact)
            """).setParameter("contact", contactId).setParameter("account", accountId).getSingleResult();
    }

    public boolean countryExists(long id) {
        return ((Number) entityManager.createNativeQuery("SELECT count(*) FROM public.countries WHERE country_id = :id")
            .setParameter("id", id).getSingleResult()).longValue() == 1;
    }

    public long saveContact(Long contactId, Map<String, Object> values) {
        if (contactId == null) {
            contactId = nextContactId();
            var query = entityManager.createNativeQuery("INSERT INTO public.third_party_contact "
                + "(third_party_contact_id, " + String.join(", ", values.keySet()) + ") VALUES (:id, "
                + values.keySet().stream().map(k -> ":" + k).collect(Collectors.joining(", ")) + ")");
            if (!CONTACT_COLUMNS.containsAll(values.keySet())) {
                throw new IllegalArgumentException("Unsupported contact column");
            }
            query.setParameter("id", contactId);
            bind(query, values);
            query.executeUpdate();
        } else {
            update("third_party_contact", "third_party_contact_id", contactId, values, CONTACT_COLUMNS);
        }
        return contactId;
    }

    public void associateContact(long accountId, Long contactId) {
        entityManager.createNativeQuery("UPDATE public.creditor_accounts SET third_party_contact_id = :contact "
            + "WHERE creditor_account_id = :id").setParameter("contact", contactId)
            .setParameter("id", accountId).executeUpdate();
    }

    public void removeUnreferencedContact(long contactId) {
        entityManager.createNativeQuery("""
            DELETE FROM public.third_party_contact t WHERE t.third_party_contact_id = :id
              AND NOT EXISTS (SELECT 1 FROM public.creditor_accounts ca WHERE ca.third_party_contact_id = :id)
              AND NOT EXISTS (SELECT 1 FROM public.respondent_accounts ra WHERE ra.third_party_contact_id = :id)
            """).setParameter("id", contactId).executeUpdate();
    }

    public void saveAlias(long partyId, Long aliasId, int sequence, String forenames, String surname) {
        if (aliasId == null) {
            entityManager.createNativeQuery("""
                INSERT INTO public.aliases (party_id, sequence_number, forenames, surname)
                VALUES (:party, :sequence, :forenames, :surname)
                """).setParameter("party", partyId).setParameter("sequence", sequence)
                .setParameter("forenames", forenames).setParameter("surname", surname).executeUpdate();
        } else {
            entityManager.createNativeQuery("""
                UPDATE public.aliases SET forenames = :forenames, surname = :surname
                WHERE alias_id = :id AND party_id = :party AND sequence_number = :sequence
                """).setParameter("id", aliasId).setParameter("party", partyId).setParameter("sequence", sequence)
                .setParameter("forenames", forenames).setParameter("surname", surname).executeUpdate();
        }
    }

    public void removeAlias(long partyId, long aliasId) {
        entityManager.createNativeQuery("DELETE FROM public.aliases WHERE alias_id = :id AND party_id = :party")
            .setParameter("id", aliasId).setParameter("party", partyId).executeUpdate();
    }

    public void advanceVersion(long accountId) {
        entityManager.createNativeQuery("UPDATE public.creditor_accounts SET version_number = version_number + 1 "
            + "WHERE creditor_account_id = :id").setParameter("id", accountId).executeUpdate();
    }

    public void flush() {
        entityManager.flush();
    }

    private long nextContactId() {
        return ((Number) entityManager.createNativeQuery("SELECT nextval('public.third_party_contact_id_seq')")
            .getSingleResult()).longValue();
    }

    private void update(String table, String idColumn, long id, Map<String, Object> values, Set<String> allowed) {
        if (values.isEmpty()) {
            return;
        }
        if (!allowed.containsAll(values.keySet())) {
            throw new IllegalArgumentException("Unsupported mutation column");
        }
        Query query = entityManager.createNativeQuery("UPDATE public." + table + " SET "
            + values.keySet().stream().map(k -> k + " = :" + k).collect(Collectors.joining(", "))
            + " WHERE " + idColumn + " = :id").setParameter("id", id);
        bind(query, values);
        if (query.executeUpdate() != 1) {
            throw new IllegalStateException("Applicant mutation target is inconsistent");
        }
    }

    private void bind(Query query, Map<String, Object> values) {
        values.forEach(query::setParameter);
    }
}
