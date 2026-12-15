package com.careconnect.patient_service.exception;

/**
 * Thrown when a DOCTOR account has no doctor profile, so a patient cannot be assigned to them.
 * GlobalExceptionHandler turns this into HTTP 409 Conflict.
 */
public class DoctorProfileMissingException extends RuntimeException {

    public DoctorProfileMissingException() {
        super("No doctor profile exists for this account; ask an admin to create one");
    }
}
