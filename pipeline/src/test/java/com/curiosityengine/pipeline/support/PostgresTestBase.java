package com.curiosityengine.pipeline.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.postgresql.PostgreSQLContainer;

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
 * <p>Tests share one database, so each test must create its own data and assert on it (not on
 * global row counts) unless it cleans up after itself.
 */
@SpringBootTest(properties = "curiosity.cli.enabled=false")
public abstract class PostgresTestBase {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17-alpine");

    static {
        POSTGRES.start();
    }
}
