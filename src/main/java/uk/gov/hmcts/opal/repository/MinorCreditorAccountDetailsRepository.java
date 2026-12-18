package uk.gov.hmcts.opal.repository;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;
import uk.gov.hmcts.opal.entity.CreditorAccountEntity;

import java.util.Optional;

public interface MinorCreditorAccountDetailsRepository extends Repository<CreditorAccountEntity, Long> {

    // Unique-key joins return at most one row. Preserve its owner for authorisation before mapping incomplete data.
    @Query(value = """
        SELECT a.creditor_account_id AS "creditorAccountId",
               a.business_unit_id AS "businessUnitId",
               a.version_number AS "versionNumber",
               p.party_id AS "partyId",
               p.organisation AS "organisation",
               p.title AS "title",
               p.forenames AS "forenames",
               p.surname AS "surname",
               p.organisation_name AS "organisationName",
               p.address_line_1 AS "addressLine1",
               p.address_line_2 AS "addressLine2",
               p.address_line_3 AS "addressLine3",
               p.address_line_4 AS "addressLine4",
               p.address_line_5 AS "addressLine5",
               p.postcode AS "postcode",
               p.country_id AS "countryId",
               c.country_name AS "countryName",
               a.bank_account_name AS "bankAccountName",
               a.bank_sort_code AS "bankSortCode",
               a.bank_account_number AS "bankAccountNumber",
               a.bank_account_reference AS "bankAccountReference",
               CAST(a.non_uk_bank_detail AS text) AS "nonUkBankDetail"
          FROM public.creditor_accounts a
          LEFT JOIN public.parties p ON p.party_id = a.minor_creditor_party_id
          LEFT JOIN public.countries c ON c.country_id = p.country_id
         WHERE a.creditor_account_id = :accountId
           AND a.creditor_account_type = 'MN'
        """, nativeQuery = true)
    Optional<MinorCreditorAccountDetailsProjection> findDetails(@Param("accountId") Long accountId);
}
