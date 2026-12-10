package com.careconnect.patient_service.auth;

/** What a logged-in staff member is allowed to do. Must match the CHECK constraint in V4. */
public enum Role {
    ADMIN,
    DOCTOR
}
