package uk.gov.hmcts.opal.config;

import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.dao.DataAccessResourceFailureException;
import uk.gov.hmcts.opal.logging.ApplicantAccountAtAGlanceAudit;
import uk.gov.hmcts.opal.repository.ApplicantAccountAtAGlanceDataSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplicantAccountAtAGlanceConfigurationTest {
    @Test
    void unavailableDefaultsNeverReturnSyntheticAccountOrReportSuccessfulAudit() {
        try (var context = new AnnotationConfigApplicationContext(ApplicantAccountAtAGlanceConfiguration.class)) {
            var source = context.getBean(ApplicantAccountAtAGlanceDataSource.class);
            assertThatThrownBy(() -> source.findApplicants(101L))
                .isInstanceOf(DataAccessResourceFailureException.class);
            assertThat(context.getBean(ApplicantAccountAtAGlanceAudit.class).record(null)).isFalse();
        }
    }

    @Test
    void suppliedAdaptersReplaceDefaults() {
        try (var context = new AnnotationConfigApplicationContext()) {
            ApplicantAccountAtAGlanceDataSource source = id -> List.of();
            ApplicantAccountAtAGlanceAudit audit = event -> true;
            context.registerBean("suppliedSource", ApplicantAccountAtAGlanceDataSource.class, () -> source);
            context.registerBean("suppliedAudit", ApplicantAccountAtAGlanceAudit.class, () -> audit);
            context.register(ApplicantAccountAtAGlanceConfiguration.class);
            context.refresh();
            assertThat(context.getBean(ApplicantAccountAtAGlanceDataSource.class)).isSameAs(source);
            assertThat(context.getBean(ApplicantAccountAtAGlanceAudit.class)).isSameAs(audit);
        }
    }
}
