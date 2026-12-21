package uk.gov.hmcts.opal.config;

import org.flywaydb.core.api.callback.Callback;
import org.flywaydb.core.api.callback.Context;
import org.flywaydb.core.api.callback.Event;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

import java.sql.SQLException;

/** Test-only provider prerequisite for contexts that validate the managed model at startup. */
@Component
@Profile("integration")
@ConditionalOnProperty(name = "spring.jpa.hibernate.ddl-auto", havingValue = "validate")
public class RespondentAccountPartyTelephoneFixture implements Callback {

    @Override
    public boolean supports(Event event, Context context) {
        return event == Event.AFTER_MIGRATE;
    }

    @Override
    public boolean canHandleInTransaction(Event event, Context context) {
        return true;
    }

    @Override
    public void handle(Event event, Context context) {
        // @Sql runs after context creation; these provisional columns must precede Hibernate validation.
        try (var statement = context.getConnection().prepareStatement("""
            SELECT count(*) AS present, count(*) FILTER (WHERE data_type='character varying'
                AND character_maximum_length=35 AND is_nullable='YES') AS compatible
            FROM information_schema.columns WHERE table_schema='public' AND table_name='parties'
                AND column_name IN ('main_telephone_number','other_telephone_number')
            """); var result = statement.executeQuery()) {
            result.next();
            if (result.getInt("present") == 0) {
                ScriptUtils.executeSqlScript(context.getConnection(),
                    new ClassPathResource("db/account-details/provisional-respondent-party.sql"));
            } else if (result.getInt("present") != 2 || result.getInt("compatible") != 2) {
                throw new IllegalStateException("Partial or incompatible test telephone provider must not be replaced");
            }
        } catch (SQLException exception) {
            throw new IllegalStateException("Test telephone provider preparation failed");
        }
    }

    @Override
    public String getCallbackName() {
        return "PO-11786 provisional test telephone columns";
    }
}
