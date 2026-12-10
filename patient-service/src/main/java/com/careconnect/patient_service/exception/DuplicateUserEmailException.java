package com.careconnect.patient_service.exception;

/**
 * Thrown when an admin creates a staff account with an email that already has one.
 * GlobalExceptionHandler turns this into an HTTP 409 Conflict. The message has no email on purpose.
 */
public class DuplicateUserEmailException extends RuntimeException {

    public DuplicateUserEmailException() {
        super("A user with this email already exists");
    }
}
