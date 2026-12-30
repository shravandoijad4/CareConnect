package com.careconnect.patient_service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnect.patient_service.support.TestDatabase;

/**
 * Integration test: the whole app starts against a REAL PostgreSQL that Docker creates just for this test.
 *
 * @Testcontainers       JUnit starts/stops the containers marked with @Container.
 * @DynamicPropertySource points the app at the container as the APP role and Flyway at it as the
 *                        owner, so row-level security is really in force (see TestDatabase).
 * @ActiveProfiles       loads application-test.yml (test secrets, no dependency on .env).
 */
@SpringBootTest
@Testcontainers
@ActiveProfiles("test")
class PatientServiceApplicationTests {

    // Same major version as docker-compose.yml, so tests match what we run locally.
    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry, postgres);
    }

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

    /** V10 took the DEFAULT 1 off every tenant column, so a write that forgets the clinic now fails. */
    @Test
    void noTenantColumnStillFallsBackToClinicOne() {
        List<String> withDefault = jdbc.queryForList("""
                select table_name from information_schema.columns
                where table_schema = 'public' and column_name = 'clinic_id' and column_default is not null
                """, String.class);
        assertThat(withDefault).isEmpty();
    }
}
