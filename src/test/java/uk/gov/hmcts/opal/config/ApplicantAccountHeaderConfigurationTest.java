package uk.gov.hmcts.opal.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.dao.DataAccessResourceFailureException;
import uk.gov.hmcts.opal.repository.ApplicantAccountHeaderDataSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountHeaderConfigurationTest {
    private final ApplicationContextRunner context = new ApplicationContextRunner()
        .withUserConfiguration(ApplicantAccountHeaderConfiguration.class);

    @Test
    void missingAdapterFailsExplicitlyInsteadOfReturningInventedData() {
        context.run(application -> {
            assertThat(application).hasSingleBean(ApplicantAccountHeaderDataSource.class);
            assertThatThrownBy(() -> application.getBean(ApplicantAccountHeaderDataSource.class).findApplicants(101L))
                .isInstanceOf(DataAccessResourceFailureException.class)
                .hasMessage("Applicant header data source is not configured");
        });
    }

    @Test
    void suppliedAdapterReplacesUnavailableDefault() {
        ApplicantAccountHeaderDataSource supplied = id -> List.of();
        context.withBean(ApplicantAccountHeaderDataSource.class, () -> supplied).run(application -> {
            assertThat(application).hasSingleBean(ApplicantAccountHeaderDataSource.class);
            assertThat(application.getBean(ApplicantAccountHeaderDataSource.class)).isSameAs(supplied);
        });
    }
}
