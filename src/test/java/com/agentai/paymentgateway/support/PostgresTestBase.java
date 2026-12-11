package com.agentai.paymentgateway.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Base class for tests that need the real PostgreSQL engine.
 *
 * <p>The container is started once per JVM in a static initializer instead of via
 * {@code @Testcontainers}/{@code @Container}: the JUnit extension stops static containers at the
 * end of each test class, which breaks Spring's cached contexts that still point at the old port.
 * Ryuk removes the container when the JVM exits.
 */
@SpringBootTest(properties = {"app.scheduling.enabled=false"})
public abstract class PostgresTestBase {

    @ServiceConnection
    static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:16-alpine");

    static {
        POSTGRES.start();
    }
}
