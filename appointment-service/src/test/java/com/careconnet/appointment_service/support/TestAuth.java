package com.careconnet.appointment_service.support;

import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import com.careconnet.appointment_service.security.TokenDetails;

/**
 * Builds the exact authentication JwtAuthFilter would have created from a valid token:
 * the email as the name, one ROLE_ authority, and TokenDetails in the details.
 *
 * Tests that call AppointmentService directly need this: without the details the service
 * layer sees a token with no clinic, which it deliberately refuses.
 */
public final class TestAuth {

    private TestAuth() {
    }

    public static Authentication of(String email, String role, Long clinicId, Long doctorId) {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                email, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        auth.setDetails(new TokenDetails(doctorId, clinicId));
        return auth;
    }

    public static void set(String email, String role, Long clinicId, Long doctorId) {
        SecurityContextHolder.getContext().setAuthentication(of(email, role, clinicId, doctorId));
    }

    public static void clear() {
        SecurityContextHolder.clearContext();
    }
}
