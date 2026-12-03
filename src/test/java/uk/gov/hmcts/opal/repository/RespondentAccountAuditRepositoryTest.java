package uk.gov.hmcts.opal.repository;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.QueryTimeoutException;
import org.springframework.jdbc.core.JdbcTemplate;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;

class RespondentAccountAuditRepositoryTest {
    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final RespondentAccountAuditRepository repository = new RespondentAccountAuditRepository(jdbc);

    @ParameterizedTest
    @CsvSource({"initialise,timeout", "finalise,timeout", "initialise,unavailable", "finalise,unavailable"})
    void preservesFailureClassificationWithoutPrivateDiagnostics(String stage, String failure) {
        var exception = failure.equals("timeout") ? new QueryTimeoutException("PRIVATE_DATABASE_DIAGNOSTIC")
            : new DataAccessResourceFailureException("PRIVATE_DATABASE_DIAGNOSTIC");
        doThrow(exception).when(jdbc).update(startsWith("CALL public.p_audit_" + stage), any(Object[].class));
        assertThatThrownBy(() -> {
            if (stage.equals("initialise")) {
                repository.initialise(930001L);
            } else {
                repository.finalise(930001L, (short) 31003, "test-bu-user");
            }
        }).isInstanceOf(exception.getClass()).hasNoCause().hasMessageNotContaining("PRIVATE_DATABASE_DIAGNOSTIC");
    }
}
