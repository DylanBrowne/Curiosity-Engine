package com.curiosityengine.pipeline.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

/**
 * Base class for integration tests that need a real PostgreSQL.
 *
 * <p>Singleton container pattern: the container is started once for the whole test JVM and never
 * stopped by JUnit (Testcontainers' Ryuk sidecar removes it when the JVM exits). This matters
 * because Spring caches the application context across test classes; with a per-class
 * {@code @Container} lifecycle, the second class would get a cached context pointing at a stopped
 * container. {@code @ServiceConnection} points Spring's DataSource at the container, and Flyway runs
 * the real migrations on startup. The CLI runner is switched off so tests drive jobs directly.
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
 * picker, or approve one, in a test.
 */
@SpringBootTest(properties = {"curiosity.cli.enabled=false", "spring.datasource.hikari.maximum-pool-size=4",
        "curiosity.stories.model=", "curiosity.stories.approved-picker="})
public abstract class PostgresTestBase {

    /** Alpine PostGIS on Postgres 17; keep in sync with docker-compose.yml. */
    private static final String IMAGE = "postgis/postgis:17-3.7-alpine";

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES =
            new PostgreSQLContainer(DockerImageName.parse(IMAGE).asCompatibleSubstituteFor("postgres"));

    static {
        POSTGRES.start();
    }
}
