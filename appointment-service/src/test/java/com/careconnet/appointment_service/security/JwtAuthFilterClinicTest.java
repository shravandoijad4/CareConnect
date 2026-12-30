package com.careconnet.appointment_service.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.util.Date;

import javax.crypto.SecretKey;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * Stage 2 of multi-tenancy: this service has no users table, so the token is the only place
 * the clinic can come from.
 */
class JwtAuthFilterClinicTest {

    private static final String SECRET = "test-only-secret-test-only-secret-1234567890";
    private static final String EMAIL = "doctor@careconnect.test";

    private final JwtAuthFilter filter = new JwtAuthFilter(new JwtService(SECRET));

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void currentUserExposesTheClinicFromTheToken() throws Exception {
        runFilter(token(7L, 3L));

        assertThat(CurrentUser.clinicId()).isEqualTo(7L);
        assertThat(CurrentUser.doctorId()).isEqualTo(3L);
        assertThat(CurrentUser.email()).isEqualTo(EMAIL);
    }

    @Test
    void adminTokenWithoutADoctorIdStillCarriesTheClinic() throws Exception {
        runFilter(token(2L, null));

        assertThat(CurrentUser.clinicId()).isEqualTo(2L);
        assertThat(CurrentUser.doctorId()).isNull();
    }

    /** A token issued before Stage 2 has no clinic. It must leave the request anonymous, not default to clinic 1. */
    @Test
    void tokenWithoutTheClinicClaimLeavesTheRequestAnonymous() throws Exception {
        runFilter(token(null, 3L));

        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
        assertThat(CurrentUser.clinicId()).isNull();
        assertThat(CurrentUser.doctorId()).isNull();
    }

    private void runFilter(String token) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.addHeader("Authorization", "Bearer " + token);
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
    }

    private static String token(Long clinicId, Long doctorId) {
        SecretKey key = Keys.hmacShaKeyFor(SECRET.getBytes(StandardCharsets.UTF_8));
        var builder = Jwts.builder()
                .subject(EMAIL)
                .claim("role", "DOCTOR")
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + 3_600_000));
        if (clinicId != null) {
            builder.claim("clinic_id", clinicId);
        }
        if (doctorId != null) {
            builder.claim("doctorId", doctorId);
        }
        return builder.signWith(key).compact();
    }
}
