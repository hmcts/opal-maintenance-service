package uk.gov.hmcts.opal.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import uk.gov.hmcts.opal.logging.ApplicantAccountAtAGlanceAudit;
import uk.gov.hmcts.opal.repository.ApplicantAccountAtAGlanceDataSource;

/** Explicit unavailable defaults until the real view and agreed audit adapters are supplied. */
@Configuration(proxyBeanMethods = false)
public class ApplicantAccountAtAGlanceConfiguration {
    @Bean
    @ConditionalOnMissingBean(ApplicantAccountAtAGlanceDataSource.class)
    public ApplicantAccountAtAGlanceDataSource applicantAccountAtAGlanceDataSource() {
        return id -> {
            throw new DataAccessResourceFailureException("Applicant summary data source is not configured");
        };
    }

    @Bean
    @ConditionalOnMissingBean(ApplicantAccountAtAGlanceAudit.class)
    public ApplicantAccountAtAGlanceAudit applicantAccountAtAGlanceAudit() {
        return event -> false;
    }
}
