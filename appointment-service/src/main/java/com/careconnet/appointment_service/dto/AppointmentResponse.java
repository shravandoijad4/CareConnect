package com.careconnet.appointment_service.dto;

import java.time.LocalDateTime;

import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;

public record AppointmentResponse(
        Long id,
        Long patientId,
        Long doctorId,
        LocalDateTime appointmentDateTime,
        AppointmentStatus status) {

    public static AppointmentResponse from(Appointment appointment) {
        return new AppointmentResponse(
                appointment.getId(),
                appointment.getPatientId(),
                appointment.getDoctorId(),
                appointment.getAppointmentDateTime(),
                appointment.getStatus());
    }
}
