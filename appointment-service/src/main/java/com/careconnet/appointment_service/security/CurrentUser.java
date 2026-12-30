package com.careconnet.appointment_service.security;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

public final class CurrentUser {

    private CurrentUser() {
    }

    public static String email() {
        Authentication auth = authentication();
        return auth == null ? null : auth.getName();
    }

    public static boolean isAdmin() {
        Authentication auth = authentication();
        if (auth == null) {
            return false;
        }
        return auth.getAuthorities().stream()
                .map(GrantedAuthority::getAuthority)
                .anyMatch("ROLE_ADMIN"::equals);
    }

    public static Long doctorId() {
        TokenDetails details = details();
        return details == null ? null : details.doctorId();
    }

    public static Long clinicId() {
        TokenDetails details = details();
        return details == null ? null : details.clinicId();
    }

    public static Long requireClinicId() {
        Long clinicId = clinicId();
        if (clinicId == null) {
            throw new IllegalStateException("No clinic on the current request");
        }
        return clinicId;
    }

    private static TokenDetails details() {
        Authentication auth = authentication();
        return auth != null && auth.getDetails() instanceof TokenDetails details ? details : null;
    }

    private static Authentication authentication() {
        return SecurityContextHolder.getContext().getAuthentication();
    }
}
