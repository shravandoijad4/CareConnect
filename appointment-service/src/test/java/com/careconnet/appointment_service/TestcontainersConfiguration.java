package com.careconnet.appointment_service;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnet.appointment_service.support.TestDatabase;

/**
 * @ServiceConnection is deliberately absent: it hands Spring the container's superuser
 * credentials, and a superuser bypasses the V5 row-level security policy. The registrar below
 * points the app at the container as the ordinary app role and Flyway at it as the owner.
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestcontainersConfiguration {

    @Bean
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer("postgres:16");
    }

    @Bean
    DynamicPropertyRegistrar databaseProperties(PostgreSQLContainer postgres) {
        return registry -> TestDatabase.register(registry, postgres);
    }
}
