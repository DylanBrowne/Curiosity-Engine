package com.curiosityengine.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.ConfigDataApplicationContextInitializer;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.core.env.StandardEnvironment;

class PipelineApplicationTest {

    @Test
    void doesNotStartWithoutAPasswordAndNamesWhatIsMissing() {
        // A context runner and not a real start, which would print the expected failure with its whole stack trace.
        new ApplicationContextRunner()
                // Without the environment variables, so that a password set on this computer cannot help.
                .withInitializer(context -> context.getEnvironment()
                        .getPropertySources()
                        .remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME))
                // Reads application.yml.
                .withInitializer(new ConfigDataApplicationContextInitializer())
                // Nothing answers there. The address in application.yml is the one of the real database.
                .withPropertyValues("spring.datasource.url=jdbc:postgresql://127.0.0.1:9/none")
                .withUserConfiguration(PipelineApplication.class)
                .run(context -> assertThat(context).getFailure().hasStackTraceContaining("CURIOSITY_DB_PASSWORD"));
    }
}
