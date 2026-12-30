package com.careconnect.patient_service.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import com.careconnect.patient_service.support.TestDatabase;

import com.careconnect.patient_service.clinic.Clinic;
import com.careconnect.patient_service.clinic.ClinicRepository;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * Stage 2 of multi-tenancy: the clinic travels in the token, and a token without one is
 * refused rather than assumed to be the default clinic.
 */
@SpringBootTest(properties = {
        "app.admin.email=seeded-admin@clinic.test",
        "app.admin.password=seeded-admin-password"
})
@AutoConfigureMockMvc
@Testcontainers
@ActiveProfiles("test")
class ClinicClaimIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        TestDatabase.register(registry, postgres);
    }

    private static final String ADMIN_EMAIL = "seeded-admin@clinic.test";
    private static final String ADMIN_PASSWORD = "seeded-admin-password";

    @Autowired MockMvc mockMvc;
    @Autowired UserRepository userRepository;
    @Autowired ClinicRepository clinicRepository;
    @Autowired JwtService jwtService;

    @Value("${app.jwt.secret}")
    String jwtSecret;

    @Test
    void seededAdminLandsInTheDefaultClinic() {
        User admin = userRepository.findByEmail(ADMIN_EMAIL).orElseThrow();
        Clinic defaultClinic = clinicRepository.findBySlug(Clinic.DEFAULT_SLUG).orElseThrow();

        assertThat(admin.getClinic()).isNotNull();
        assertThat(admin.getClinic().getId()).isEqualTo(defaultClinic.getId());
        assertThat(admin.getClinic().getSlug()).isEqualTo(Clinic.DEFAULT_SLUG);
    }

    @Test
    void loginTokenCarriesTheUsersClinicId() throws Exception {
        String token = login();
        Claims claims = jwtService.parse(token).orElseThrow();
        Long expected = userRepository.findByEmail(ADMIN_EMAIL).orElseThrow().getClinic().getId();

        assertThat(claims.get(JwtService.CLINIC_ID_CLAIM, Number.class)).isNotNull();
        assertThat(claims.get(JwtService.CLINIC_ID_CLAIM, Number.class).longValue()).isEqualTo(expected);
    }

    @Test
    void tokenWithTheClinicClaimIsAccepted() throws Exception {
        mockMvc.perform(get("/api/patients").header(HttpHeaders.AUTHORIZATION, "Bearer " + login()))
                .andExpect(status().isOk());
    }

    /** A token issued before Stage 2 has no clinic. It must be refused, never read as clinic 1. */
    @Test
    void tokenWithoutTheClinicClaimIsRejected() throws Exception {
        mockMvc.perform(get("/api/patients")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer " + legacyTokenWithoutClinic()))
                .andExpect(status().isUnauthorized());
    }

    private String login() throws Exception {
        String body = mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"" + ADMIN_EMAIL + "\",\"password\":\"" + ADMIN_PASSWORD + "\"}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return body.replaceAll(".*\"token\"\s*:\s*\"([^\"]+)\".*", "$1");
    }

    private String legacyTokenWithoutClinic() {
        SecretKey key = Keys.hmacShaKeyFor(jwtSecret.getBytes(StandardCharsets.UTF_8));
        return Jwts.builder()
                .subject(ADMIN_EMAIL)
                .claim("role", Role.ADMIN.name())
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3_600_000))
                .signWith(key)
                .compact();
    }
}
