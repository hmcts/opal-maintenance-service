package uk.gov.hmcts.opal.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import uk.gov.hmcts.opal.repository.ApplicantAccountHeaderDataSource;

/** Keeps missing persistence integration explicit; tests provide a mocked header source. */
@Configuration(proxyBeanMethods = false)
public class ApplicantAccountHeaderConfiguration {
    @Bean
    @ConditionalOnMissingBean(ApplicantAccountHeaderDataSource.class)
    public ApplicantAccountHeaderDataSource applicantAccountHeaderDataSource() {
        return id -> {
            throw new DataAccessResourceFailureException("Applicant header data source is not configured");
        };
    }
}
