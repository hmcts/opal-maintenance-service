package uk.gov.hmcts.opal.logging;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import uk.gov.hmcts.opal.BaseIntegrationTest;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.logging.integration.service.LoggingService;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraEpic;
import uk.hmcts.zephyr.automation.junit5.annotations.JiraStory;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@TestPropertySource(properties = {
    "spring.flyway.locations=classpath:db/migration/ddl",
    "opal.redis.enabled=false",
    "management.health.redis.enabled=false"
})
class ApplicantAccountAlterationPersonalDataLoggingTransactionIntegrationTest extends BaseIntegrationTest {
    @Autowired
    private ApplicantAccountAlterationPersonalDataLogging logging;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @MockitoBean
    private LoggingService transport;

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void publishesOnlyAfterCommit() {
        when(transport.personalDataAccessLogAsync(any())).thenReturn(true);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            publish();
            verifyNoInteractions(transport);
        });
        verify(transport).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void rollbackDoesNotSubmit() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            publish();
            status.setRollbackOnly();
        });
        verifyNoInteractions(transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void outsideTransactionDoesNotSubmit() {
        publish();
        verifyNoInteractions(transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void emptySubjectsAfterCommitDoNotSubmit() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status ->
            logging.publish(Set.of(), Set.of(), user(), "synthetic-correlation"));
        verifyNoInteractions(transport);
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void falseAfterCommitDoesNotEscape() {
        when(transport.personalDataAccessLogAsync(any())).thenReturn(false);
        assertThatCode(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> publish()))
            .doesNotThrowAnyException();
        verify(transport).personalDataAccessLogAsync(any());
    }

    @Test
    @JiraStory("PO-11779")
    @JiraEpic("PO-6507")
    void exceptionAfterCommitDoesNotEscape() {
        when(transport.personalDataAccessLogAsync(any())).thenThrow(new IllegalStateException("PRIVATE_TRANSPORT"));
        assertThatCode(() -> new TransactionTemplate(transactionManager).executeWithoutResult(status -> publish()))
            .doesNotThrowAnyException();
        verify(transport).personalDataAccessLogAsync(any());
    }

    private void publish() {
        logging.publish(Set.of(4L), Set.of(6L), user(), "synthetic-correlation");
    }

    private static MaintenanceUser user() {
        return new MaintenanceUser(123L, "synthetic-bu-user", "Synthetic actor", "192.0.2.1");
    }
}
