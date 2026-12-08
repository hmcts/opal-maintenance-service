package uk.gov.hmcts.opal.support;

import org.hibernate.resource.jdbc.spi.StatementInspector;
import org.springframework.boot.hibernate.autoconfigure.HibernatePropertiesCustomizer;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

@TestConfiguration(proxyBeanMethods = false)
public class RespondentAccountSqlCaptureConfiguration {
    @Bean
    public StatementCapture accountStatementCapture() {
        return new StatementCapture();
    }

    @Bean
    public HibernatePropertiesCustomizer accountSqlCapture(StatementCapture capture) {
        return properties -> properties.put("hibernate.session_factory.statement_inspector", capture);
    }

    public static final class StatementCapture implements StatementInspector {
        private final List<String> statements = new CopyOnWriteArrayList<>();

        @Override
        public String inspect(String sql) {
            statements.add(sql);
            return sql;
        }

        public void clear() {
            statements.clear();
        }

        public List<String> accountSelects() {
            return statements.stream().filter(sql -> sql.toLowerCase(Locale.ROOT)
                .contains("from public.respondent_accounts")).toList();
        }

        public List<String> accountUpdates() {
            return statements.stream().filter(sql -> sql.toLowerCase(Locale.ROOT)
                .contains("update public.respondent_accounts")).toList();
        }
    }
}
