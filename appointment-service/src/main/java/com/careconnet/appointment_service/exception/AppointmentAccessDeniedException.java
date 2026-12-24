package com.careconnet.appointment_service.exception;

public class AppointmentAccessDeniedException extends RuntimeException {

    public AppointmentAccessDeniedException(String message) {
        super(message);
    }

    public static AppointmentAccessDeniedException notYourAppointment() {
        return new AppointmentAccessDeniedException("You may only change your own appointments");
    }

    public static AppointmentAccessDeniedException notYourself() {
        return new AppointmentAccessDeniedException("You may only book appointments for yourself");
    }
}
