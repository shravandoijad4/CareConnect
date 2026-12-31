package com.careconnect.patient_service.provisioning;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.security.crypto.password.PasswordEncoder;

import tools.jackson.databind.json.JsonMapper;

@Configuration
public class ProvisioningConfig {

    @Bean
    ClinicProvisioningService clinicProvisioningService(
            @Value("${spring.flyway.url}") String url,
            @Value("${spring.flyway.user}") String username,
            @Value("${spring.flyway.password}") String password,
            PasswordEncoder passwordEncoder,
            JsonMapper jsonMapper) {
        return new ClinicProvisioningService(
                new DriverManagerDataSource(url, username, password), passwordEncoder, jsonMapper);
    }
}
