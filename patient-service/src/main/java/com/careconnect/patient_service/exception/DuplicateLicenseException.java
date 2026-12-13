package com.careconnect.patient_service.exception;

/** Thrown when a license number already belongs to another doctor. Turned into HTTP 409. */
public class DuplicateLicenseException extends RuntimeException {

    public DuplicateLicenseException() {
        super("A doctor with this license number already exists");
    }
}
