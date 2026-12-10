package uk.gov.hmcts.opal.repository;

import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.stereotype.Repository;
import uk.gov.hmcts.opal.exception.RespondentAccountAuditException;

@Repository
@RequiredArgsConstructor
public class RespondentAccountAuditRepository {
    private final JdbcTemplate jdbc;

    public void initialise(long accountId) {
        try {
            jdbc.update(
                "CALL public.p_audit_initialise(?, 'respondent_accounts'::public.t_associated_record_type_enum)",
                accountId);
        } catch (QueryTimeoutException exception) {
            throw new QueryTimeoutException("Respondent account audit initialisation timed out");
        } catch (DataAccessResourceFailureException exception) {
            throw new DataAccessResourceFailureException("Respondent account audit initialisation unavailable");
        } catch (DataAccessException exception) {
            throw new RespondentAccountAuditException("Respondent account audit initialisation failed");
        }
    }

    public void finalise(long accountId, short businessUnitId, String amendedBy) {
        try {
            jdbc.update("""
                CALL public.p_audit_finalise(?, 'respondent_accounts'::public.t_associated_record_type_enum,
                    CAST(? AS smallint), CAST(? AS varchar), 'ACCOUNT_DETAILS'::varchar)
                """, accountId, businessUnitId, amendedBy);
        } catch (QueryTimeoutException exception) {
            throw new QueryTimeoutException("Respondent account audit finalisation timed out");
        } catch (DataAccessResourceFailureException exception) {
            throw new DataAccessResourceFailureException("Respondent account audit finalisation unavailable");
        } catch (DataAccessException exception) {
            throw new RespondentAccountAuditException("Respondent account audit finalisation failed");
        }
    }
}
