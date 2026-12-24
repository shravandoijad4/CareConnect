
package com.careconnet.appointment_service.dto;

import java.time.LocalDateTime;

import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;

public record AppointmentResponse(
        Long id,
        Long patientId,
        Long doctorId,
        String patientName,
        String doctorName,
        LocalDateTime appointmentDateTime,
        AppointmentStatus status) {

    public static AppointmentResponse from(Appointment appointment) {
        return new AppointmentResponse(
                appointment.getId(),
                appointment.getPatientId(),
                appointment.getDoctorId(),
                appointment.getPatientName(),
                appointment.getDoctorName(),
                appointment.getAppointmentDateTime(),
                appointment.getStatus()
        );
    }

    public static AppointmentResponse from(
            Appointment appointment,
            PatientResponse patient) {

        String patientName = patient.firstName() + " " + patient.lastName();

        return new AppointmentResponse(
                appointment.getId(),
                appointment.getPatientId(),
                appointment.getDoctorId(),
                patientName,
                appointment.getDoctorName(),
                appointment.getAppointmentDateTime(),
                appointment.getStatus()
        );
    }
}
