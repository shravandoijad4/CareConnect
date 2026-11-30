package com.careconnect.patient_service.exception;

/**
 * Thrown when a patient with the requested id does not exist.
 * GlobalExceptionHandler turns this into an HTTP 404 Not Found.
 */
public class PatientNotFoundException extends RuntimeException {

    public PatientNotFoundException(Long id) {
        super("Patient not found with id: " + id);
    }
}
