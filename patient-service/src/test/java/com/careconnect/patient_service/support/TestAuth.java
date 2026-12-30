package com.careconnect.patient_service.support;

import java.util.List;

import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

import com.careconnect.patient_service.auth.Role;

/**
 * Builds the exact authentication JwtAuthFilter would have created from a valid token:
 * the email as the name, one ROLE_ authority, and the clinic id in the details.
 *
 * @WithMockUser cannot be used any more: it leaves details null, which is the "token without a
 * clinic" case the service layer deliberately refuses.
 */
public final class TestAuth {

    private TestAuth() {
    }

    public static Authentication of(String email, Role role, Long clinicId) {
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                email, null, List.of(new SimpleGrantedAuthority("ROLE_" + role.name())));
        auth.setDetails(clinicId);
        return auth;
    }

    public static void set(String email, Role role, Long clinicId) {
        SecurityContextHolder.getContext().setAuthentication(of(email, role, clinicId));
    }

    public static void clear() {
        SecurityContextHolder.clearContext();
    }
}
