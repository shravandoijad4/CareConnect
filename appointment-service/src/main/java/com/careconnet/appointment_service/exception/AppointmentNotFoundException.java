package com.careconnet.appointment_service.exception;

public class AppointmentNotFoundException extends RuntimeException {

    public AppointmentNotFoundException(String message) {
        super(message);
    }

    public static AppointmentNotFoundException forId(Long id) {
        return new AppointmentNotFoundException("Appointment not found: " + id);
    }
}
