package com.curiosityengine.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.curiosityengine.api.support.ApiTestBase;
import java.sql.SQLException;
import java.time.Duration;
import javax.sql.DataSource;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.server.autoconfigure.ServerProperties;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class DatabaseConnectionIT extends ApiTestBase {

    private static final String INSERT = "insert into curated.suggestion (qid) values ('Q1')";

    @Autowired
    private DataSource dataSource;

    @Autowired
    private JdbcClient jdbc;

    @Autowired
    private ServerProperties server;

    @Test
    void writeIsRefused() {
        var transaction = new TransactionTemplate(new DataSourceTransactionManager(dataSource));

        assertFailsWith("25006", () -> jdbc.sql(INSERT).update());
        assertFailsWith("25006", () -> transaction.execute(status -> jdbc.sql(INSERT).update()));
    }

    @Test
    void slowQueryIsCut() {
        long start = System.nanoTime();

        assertFailsWith("57014", () -> jdbc.sql("select pg_sleep(5)").query().singleRow());

        assertThat(Duration.ofNanos(System.nanoTime() - start))
                .isBetween(Duration.ofMillis(1900), Duration.ofSeconds(4));
    }

    @Test
    void listensOnThisComputerOnly() {
        assertThat(server.getAddress()).isNotNull();
        assertThat(server.getAddress().isLoopbackAddress()).isTrue();
    }

    @Test
    void doesNotStartWithoutAPasswordAndNamesWhatIsMissing() {
        // Without the environment variables, so that a password set on this computer cannot help.
        var environment = new StandardEnvironment();
        environment.getPropertySources().remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        var application = new SpringApplicationBuilder(ApiApplication.class)
                .environment(environment)
                .web(WebApplicationType.NONE);

        assertThatThrownBy(() -> application.run().close())
                .hasStackTraceContaining("CURIOSITY_API_DB_PASSWORD");
    }

    private static void assertFailsWith(String sqlState, ThrowingCallable statement) {
        assertThatThrownBy(statement)
                .rootCause()
                .isInstanceOfSatisfying(SQLException.class,
                        cause -> assertThat(cause.getSQLState()).isEqualTo(sqlState));
    }
}
