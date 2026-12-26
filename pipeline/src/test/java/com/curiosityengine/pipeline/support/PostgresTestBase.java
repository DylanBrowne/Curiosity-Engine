package com.curiosityengine.pipeline.support;

import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Base class for integration tests that need a real PostgreSQL.
 *
 * <p>Singleton container pattern: the container is started once for the whole test JVM and never
 * stopped by JUnit (Testcontainers' Ryuk sidecar removes it when the JVM exits). This matters
 * because Spring caches the application context across test classes; with a per-class
 * {@code @Container} lifecycle, the second class would get a cached context pointing at a stopped
 * container. Flyway runs the real migrations on startup. The CLI runner is switched off so tests drive
 * jobs directly.
 *
 * <p>The code under test connects as {@code curiosity_pipeline}, as it does outside the tests, so a right
 * that is missing shows here. That is why there is no {@code @ServiceConnection}: it would hand over the
 * superuser.
 *
 * <p>A test class with settings of its own gets its own Spring context, with its own connection pool, and
 * all of them stay open until the end. Postgres allows 100 connections by default and a pool opens 10 unless
 * told otherwise, so the pools are kept small here.
 *
 * <p>Tests share one database, so each test must create its own data and assert on it (not on
 * global row counts) unless it cleans up after itself.
 *
 * <p>The story picker and its approval are blanked here, because these properties outrank the environment and
 * {@code application.yml}. Neither a variable set for a real run nor a committed approval may switch on the paid
 * picker, or approve one, in a test. The file of written hooks has no hook, only
 * lines for the places that tests want suggested, so that no test depends on real hooks.
 */
@SpringBootTest(properties = {"curiosity.cli.enabled=false", "spring.datasource.hikari.maximum-pool-size=4",
        "curiosity.stories.model=", "curiosity.stories.approved-picker=",
        "curiosity.graph.written-hooks=classpath:hooks/no-hooks.tsv"})
public abstract class PostgresTestBase {

    /** Alpine PostGIS on Postgres 17; keep in sync with docker-compose.yml. */
    private static final String IMAGE = "postgis/postgis:17-3.7-alpine";

    /** Where the container finds docker/postgres/roles.sql, which makes the users. As in docker-compose.yml. */
    protected static final String ROLES_SCRIPT = "/docker-entrypoint-initdb.d/20-roles.sql";

    private static final String PIPELINE_USER = "curiosity_pipeline";

    /** Made for this run only. The user has no password until somebody sets one. */
    private static final String PIPELINE_PASSWORD = UUID.randomUUID().toString();

    protected static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
                    .withCopyFileToContainer(MountableFile.forClasspathResource("roles.sql"), ROLES_SCRIPT);

    static {
        POSTGRES.start();
        setPasswordOfThePipeline();
    }

    @DynamicPropertySource
    static void connectAsThePipeline(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> PIPELINE_USER);
        registry.add("spring.datasource.password", () -> PIPELINE_PASSWORD);
    }

    /** Connects to a database of the container as its superuser. */
    protected static DataSource asAdministrator(String database) {
        return connect(database, POSTGRES.getUsername(), POSTGRES.getPassword());
    }

    /** Connects to a database of the container as the pipeline does. */
    protected static DataSource asPipeline(String database) {
        return connect(database, PIPELINE_USER, PIPELINE_PASSWORD);
    }

    private static DataSource connect(String database, String user, String password) {
        String url = "jdbc:postgresql://%s:%d/%s".formatted(
                POSTGRES.getHost(), POSTGRES.getMappedPort(PostgreSQLContainer.POSTGRESQL_PORT), database);
        return new DriverManagerDataSource(url, user, password);
    }

    private static void setPasswordOfThePipeline() {
        try {
            // ALTER ROLE takes no parameters. A UUID has nothing to escape.
            JdbcClient.create(asAdministrator(POSTGRES.getDatabaseName()))
                    .sql("alter role " + PIPELINE_USER + " password '" + PIPELINE_PASSWORD + "'")
                    .update();
        } catch (DataAccessException e) {
            // Without the cause: Spring's message repeats the statement, so the password would reach the test report.
            throw new IllegalStateException("Could not set the password of " + PIPELINE_USER + ": "
                    + e.getMostSpecificCause().getMessage());
        }
    }
}
