package uk.gov.hmcts.opal.controllers.advice;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import jakarta.persistence.OptimisticLockException;
import jakarta.persistence.PersistenceException;
import org.hibernate.exception.GenericJDBCException;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.jpa.JpaSystemException;

import java.sql.SQLException;
import java.sql.SQLTimeoutException;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class NotesExceptionHandlerTest {

    @ParameterizedTest
    @MethodSource("failures")
    void preservesTheFailureCategoryWithoutPublishingNativeDiagnostics(RuntimeException failure, int status) {
        var logger = (Logger) LoggerFactory.getLogger(NotesExceptionHandler.class);
        var appender = new ListAppender<ILoggingEvent>();
        appender.start();
        logger.addAppender(appender);
        try {
            var response = new NotesExceptionHandler().handlePersistenceFailure(failure);
            assertThat(response.getStatusCode().value()).isEqualTo(status);
            assertThat(response.getBody().getStatus()).isEqualTo(status);
            assertThat(response.getBody().getProperties().get("operation_id")).isNotNull();
            assertThat(response.getBody().toString()).doesNotContain("PRIVATE_NOTE_SQL");
            assertThat(appender.list).isNotEmpty().allSatisfy(entry -> {
                assertThat(entry.getFormattedMessage()).doesNotContain("PRIVATE_NOTE_SQL");
                assertThat(entry.getThrowableProxy()).isNull();
            });
        } finally {
            logger.detachAppender(appender);
            appender.stop();
        }
    }

    private static Stream<Arguments> failures() {
        return Stream.of(
            Arguments.of(new DataIntegrityViolationException("PRIVATE_NOTE_SQL", sql("23505")), 409),
            Arguments.of(new JpaSystemException(new PersistenceException("PRIVATE_NOTE_SQL", sql("XX000"))), 500),
            Arguments.of(new GenericJDBCException("PRIVATE_NOTE_SQL", sql("XX000")), 500),
            Arguments.of(new GenericJDBCException("PRIVATE_NOTE_SQL", sql("08006")), 503),
            Arguments.of(new JpaSystemException(new PersistenceException("PRIVATE_NOTE_SQL", sql("08001"))), 503),
            Arguments.of(new JpaSystemException(new PersistenceException("PRIVATE_NOTE_SQL",
                new SQLTimeoutException("PRIVATE_NOTE_SQL", "57014"))), 408),
            Arguments.of(new JpaSystemException(new OptimisticLockException("PRIVATE_NOTE_SQL")), 409));
    }

    private static SQLException sql(String state) {
        return new SQLException("PRIVATE_NOTE_SQL", state);
    }
}
