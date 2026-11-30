package com.careconnect.patient_service.exception;

/**
 * Thrown when someone tries to register a patient with an email that is already used.
 * GlobalExceptionHandler turns this into an HTTP 409 Conflict.
 */
public class DuplicateEmailException extends RuntimeException {

    public DuplicateEmailException(String email) {
        super("Email already registered: " + email);
    }
}
