package uk.gov.hmcts.opal.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessResourceFailureException;
import uk.gov.hmcts.opal.authorisation.ApplicantAccountUpdatePolicy;
import uk.gov.hmcts.opal.authorisation.MaintenanceUser;
import uk.gov.hmcts.opal.dto.ApplicantAccountEdit;
import uk.gov.hmcts.opal.dto.ApplicantAccountUpdateResult;
import uk.gov.hmcts.opal.dto.ApplicantAccountUpdateState;
import uk.gov.hmcts.opal.repository.ApplicantAccountUpdateDataSource;

import java.time.Instant;
import java.util.List;

/** Defaults cannot save fictitious data. HTTP tests supply mocked DB and policy adapters. */
@Configuration(proxyBeanMethods = false)
public class ApplicantAccountUpdateConfiguration {
    @Bean
    @ConditionalOnMissingBean(ApplicantAccountUpdateDataSource.class)
    public ApplicantAccountUpdateDataSource applicantAccountUpdateDataSource() {
        return new ApplicantAccountUpdateDataSource() {
            @Override
            public List<ApplicantAccountUpdateState> lockApplicants(Long id) {
                throw unavailable();
            }

            @Override
            public void initialiseAudit(ApplicantAccountUpdateState before, MaintenanceUser user) {
                throw unavailable();
            }

            @Override
            public ApplicantAccountUpdateResult save(ApplicantAccountUpdateState before, ApplicantAccountEdit edit,
                                                       MaintenanceUser user, Instant occurredAt) {
                throw unavailable();
            }

            @Override
            public void flush() {
                throw unavailable();
            }

            @Override
            public void finaliseAudit(ApplicantAccountUpdateState before, MaintenanceUser user) {
                throw unavailable();
            }

            @Override
            public long incrementVersion(Long id, long expectedVersion) {
                throw unavailable();
            }
        };
    }

    @Bean
    @ConditionalOnMissingBean(ApplicantAccountUpdatePolicy.class)
    public ApplicantAccountUpdatePolicy applicantAccountUpdatePolicy() {
        return (edit, state, user) -> {
            throw new DataAccessResourceFailureException("Applicant amendment policy is not configured");
        };
    }

    private static DataAccessResourceFailureException unavailable() {
        return new DataAccessResourceFailureException("Applicant amendment database adapter is not configured");
    }
}
