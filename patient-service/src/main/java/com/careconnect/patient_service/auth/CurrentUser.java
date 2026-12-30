package com.careconnect.patient_service.auth;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

/** Reads what JwtAuthFilter put on the authentication for the request being handled. */
public final class CurrentUser {

    private CurrentUser() {
    }

    public static Long clinicId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && auth.getDetails() instanceof Long clinicId ? clinicId : null;
    }

    public static Long requireClinicId() {
        Long clinicId = clinicId();
        if (clinicId == null) {
            throw new IllegalStateException("No clinic on the current request");
        }
        return clinicId;
    }
}
