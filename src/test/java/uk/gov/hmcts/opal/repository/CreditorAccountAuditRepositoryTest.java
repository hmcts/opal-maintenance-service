package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;
import uk.gov.hmcts.opal.exception.CreditorAccountAuditException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

class CreditorAccountAuditRepositoryTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final CreditorAccountAuditRepository repository = new CreditorAccountAuditRepository(jdbc);

    @Test
    void initialisesTheCreditorAccountOnTheConfiguredConnection() {
        repository.initialise(957001L);
        var sql = ArgumentCaptor.forClass(String.class);
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(sql.capture(), args.capture());
        assertThat(sql.getValue()).contains("CALL public.p_audit_initialise(",
            "'creditor_accounts'::public.t_associated_record_type_enum");
        assertThat(args.getValue()).containsExactly(957001L);
    }

    @Test
    void finalisesWithStoredOwnershipActorAndAccountDetailsFunction() {
        repository.finalise(957001L, (short) 31003, "caseworker-792");
        var sql = ArgumentCaptor.forClass(String.class);
        var args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbc).update(sql.capture(), args.capture());
        assertThat(sql.getValue()).contains("CALL public.p_audit_finalise(",
            "'creditor_accounts'::public.t_associated_record_type_enum", "'ACCOUNT_DETAILS'::varchar");
        assertThat(args.getValue()).containsExactly(957001L, (short) 31003, "caseworker-792");
    }

    @ParameterizedTest
    @CsvSource({"initialise,timeout", "finalise,timeout", "initialise,unavailable", "finalise,unavailable",
        "initialise,integrity", "finalise,integrity"})
    void preservesSafeFailureCategoriesWithoutDatabaseValues(String stage, String failure) {
        var exception = switch (failure) {
            case "timeout" -> new QueryTimeoutException("SYNTHETIC_PRIVATE_BANK_ERROR");
            case "unavailable" -> new DataAccessResourceFailureException("SYNTHETIC_PRIVATE_BANK_ERROR");
            default -> new DataIntegrityViolationException("SYNTHETIC_PRIVATE_BANK_ERROR");
        };
        doThrow(exception).when(jdbc).update(startsWith("CALL public.p_audit_" + stage), any(Object[].class));
        var expected = failure.equals("integrity") ? CreditorAccountAuditException.class : exception.getClass();
        assertThatThrownBy(() -> {
            if (stage.equals("initialise")) {
                repository.initialise(957001L);
            } else {
                repository.finalise(957001L, (short) 31003, "caseworker-792");
            }
        }).isInstanceOf(expected).hasNoCause().hasMessageNotContaining("SYNTHETIC_PRIVATE_BANK_ERROR");
    }
}
