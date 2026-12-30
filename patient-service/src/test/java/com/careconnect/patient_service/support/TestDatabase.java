package com.careconnect.patient_service.support;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Wires a Testcontainers Postgres into the application the way production is wired: the app
 * connects as the ordinary role V11 creates, Flyway connects as the container's owner.
 *
 * @ServiceConnection cannot be used for this - it hands Spring the container's own superuser
 * credentials, and a superuser bypasses row-level security, so every RLS assertion would pass
 * without any policy doing work.
 */
public final class TestDatabase {

    public static final String APP_USER = "careconnect_app";
    public static final String APP_PASSWORD = "test-app-password";

    private TestDatabase() {
    }

    public static void register(DynamicPropertyRegistry registry, PostgreSQLContainer postgres) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", () -> APP_USER);
        registry.add("spring.datasource.password", () -> APP_PASSWORD);
        registry.add("spring.flyway.url", postgres::getJdbcUrl);
        registry.add("spring.flyway.user", postgres::getUsername);
        registry.add("spring.flyway.password", postgres::getPassword);
    }

    /** Fixtures and raw probes only: the container owner is a superuser, so it sees every clinic. */
    public static JdbcTemplate ownerJdbc(PostgreSQLContainer postgres) {
        return new JdbcTemplate(new DriverManagerDataSource(
                postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword()));
    }

    /** A connection as the application role, outside Spring, for tests that run raw SQL. */
    public static DataSource appDataSource(PostgreSQLContainer postgres) {
        return new DriverManagerDataSource(postgres.getJdbcUrl(), APP_USER, APP_PASSWORD);
    }

    public static void truncateTenantTables(JdbcTemplate ownerJdbc) {
        ownerJdbc.execute("truncate patients, audit_logs, doctor_profiles, users restart identity cascade");
    }
}
