package com.curiosityengine.api.support;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.DockerClientFactory;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

/**
 * Base class for the API's tests against a real PostgreSQL.
 *
 * <p>Two users, as outside the tests, so a right that is missing shows here. The migrations and the test data go in as
 * {@code curiosity_pipeline}, and the API under test connects as {@code curiosity_api}. That is why there is no
 * {@code @ServiceConnection}: it would hand the API the superuser.
 *
 * <p>The container is started once for the whole test JVM and never stopped by JUnit, because Spring caches the
 * application context across test classes. A test class with settings of its own gets its own context with its own
 * connection pool, and all of them stay open until the end, so the pools are kept small.
 *
 * <p>Tests share one database. A test that reads the graph calls {@code graph.clear()} and writes its own.
 */
@SpringBootTest(properties = "spring.datasource.hikari.maximum-pool-size=4")
@AutoConfigureMockMvc
public abstract class ApiTestBase {

    /** Alpine PostGIS on Postgres 17; keep in sync with docker-compose.yml. */
    private static final String IMAGE = "postgis/postgis:17-3.7-alpine";

    private static final String API_USER = "curiosity_api";
    private static final String PIPELINE_USER = "curiosity_pipeline";

    /** Made for this run only. The users have no password until somebody sets one. */
    private static final String API_PASSWORD = UUID.randomUUID().toString();
    private static final String PIPELINE_PASSWORD = UUID.randomUUID().toString();

    /**
     * The database compares text as a dictionary does. The Alpine image compares by code point by default, so a query
     * that lacks {@code collate "C"} would pass here and order differently on another computer.
     */
    private static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"))
                    .withCopyFileToContainer(
                            MountableFile.forClasspathResource("roles.sql"), "/docker-entrypoint-initdb.d/20-roles.sql")
                    .withEnv("POSTGRES_INITDB_ARGS", "--locale-provider=icu --icu-locale=en-US");

    /** Writes the test data, as the pipeline's user. */
    protected static final GraphFixture graph;

    static {
        POSTGRES.start();
        var administrator = JdbcClient.create(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        setPassword(administrator, PIPELINE_USER, PIPELINE_PASSWORD);
        setPassword(administrator, API_USER, API_PASSWORD);
        var pipeline = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), PIPELINE_USER, PIPELINE_PASSWORD);
        Flyway.configure().dataSource(pipeline).load().migrate();
        graph = new GraphFixture(pipeline);
    }

    @Autowired
    protected MockMvc mvc;

    /**
     * Runs while the database says nothing at all: its container is paused, so connections stay open and nothing comes
     * back over them. Only the container that this class started is paused, and it runs again when this method ends.
     * The other test classes use it too, one after another, so none of them meets the pause.
     */
    protected static void whileDatabaseIsSilent(Runnable requests) {
        var docker = DockerClientFactory.instance().client();
        docker.pauseContainerCmd(POSTGRES.getContainerId()).exec();
        try {
            requests.run();
        } finally {
            docker.unpauseContainerCmd(POSTGRES.getContainerId()).exec();
        }
    }

    private static void setPassword(JdbcClient administrator, String user, String password) {
        try {
            // ALTER ROLE takes no parameters. A UUID has nothing to escape.
            administrator.sql("alter role " + user + " password '" + password + "'").update();
        } catch (DataAccessException e) {
            // Without the cause: Spring's message repeats the statement, so the password would reach the test report.
            throw new IllegalStateException("Could not set the password of " + user + ": "
                    + e.getMostSpecificCause().getMessage());
        }
    }

    @DynamicPropertySource
    static void connectAsTheApiUser(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", () -> API_USER);
        registry.add("spring.datasource.password", () -> API_PASSWORD);
    }
}
