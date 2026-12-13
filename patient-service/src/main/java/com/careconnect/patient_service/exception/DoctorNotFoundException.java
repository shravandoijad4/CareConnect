package com.careconnect.patient_service.exception;

/** Thrown when a doctor profile does not exist. GlobalExceptionHandler turns this into HTTP 404. */
public class DoctorNotFoundException extends RuntimeException {

    public DoctorNotFoundException() {
        super("Doctor not found");
    }
}
