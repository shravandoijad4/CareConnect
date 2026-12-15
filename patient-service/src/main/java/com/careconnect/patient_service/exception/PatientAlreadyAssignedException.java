package com.careconnect.patient_service.exception;

/**
 * Thrown when a claim fails because the patient is not claimable (already assigned to another
 * doctor, or gone). GlobalExceptionHandler turns this into HTTP 409 Conflict.
 */
public class PatientAlreadyAssignedException extends RuntimeException {

    public PatientAlreadyAssignedException() {
        super("Patient is already assigned to a doctor");
    }
}
