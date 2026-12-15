package com.careconnect.patient_service;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Integration test: the whole app starts against a REAL PostgreSQL that Docker creates just for this test.
 *
 * @Testcontainers     JUnit starts/stops the containers marked with @Container.
 * @ServiceConnection  Spring Boot reads the container's random URL, user and password and uses them
 *                     as the datasource, so no database settings are needed in the test.
 * @ActiveProfiles     loads application-test.yml (test secrets, no dependency on .env).
 */
@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
class PatientServiceApplicationTests {

    // Same major version as docker-compose.yml, so tests match what we run locally.
    @Container
    @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired
    JdbcTemplate jdbc;

    /** Passes only if every Flyway migration ran and every entity matches its table (ddl-auto: validate). */
    @Test
    void contextLoads() {
    }

    @Test
    void latestMigrationCreatedPatientDoctorColumn() {
        Integer columns = jdbc.queryForObject("""
                select count(*) from information_schema.columns
                where table_name = 'patients' and column_name = 'doctor_id'
                """, Integer.class);
        assertThat(columns).isEqualTo(1);
    }
}
