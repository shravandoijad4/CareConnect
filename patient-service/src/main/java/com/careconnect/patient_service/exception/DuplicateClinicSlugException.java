package com.careconnect.patient_service.exception;

public class DuplicateClinicSlugException extends RuntimeException {

    public DuplicateClinicSlugException() {
        super("That clinic address is already taken");
    }
}
