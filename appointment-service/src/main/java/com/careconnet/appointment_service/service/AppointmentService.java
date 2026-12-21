package com.careconnet.appointment_service.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnet.appointment_service.dto.AppointmentResponse;
import com.careconnet.appointment_service.dto.CreateAppointmentRequest;
import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;
import com.careconnet.appointment_service.exception.AppointmentNotFoundException;
import com.careconnet.appointment_service.repository.AppointmentRepository;

@Service
@Transactional(readOnly = true)
public class AppointmentService {

    private final AppointmentRepository appointmentRepository;

    public AppointmentService(AppointmentRepository appointmentRepository) {
        this.appointmentRepository = appointmentRepository;
    }

    /**
     * Loads the managed entity. Kept private: callers outside the service get DTOs,
     * while update/changeStatus need the real entity so dirty checking persists changes.
     */
    private Appointment getEntity(Long id) {
        return appointmentRepository.findById(id)
                .orElseThrow(() -> AppointmentNotFoundException.forId(id));
    }

    @Transactional
    public AppointmentResponse createAppointment(CreateAppointmentRequest request) {
        Appointment appointment = new Appointment();
        appointment.setPatientId(request.getPatientId());
        appointment.setDoctorId(request.getDoctorId());
        appointment.setPatientName(request.getPatientName());
        appointment.setDoctorName(request.getDoctorName());
        appointment.setAppointmentDateTime(request.getAppointmentDateTime());
        appointment.setStatus(AppointmentStatus.SCHEDULED);

        return AppointmentResponse.from(appointmentRepository.save(appointment));
    }

    public List<AppointmentResponse> getAllAppointments() {
        return appointmentRepository.findAll().stream()
                .map(AppointmentResponse::from)
                .toList();
    }

    public AppointmentResponse findById(Long id) {
        return AppointmentResponse.from(getEntity(id));
    }

    public List<AppointmentResponse> findByPatientId(Long patientId) {
        return appointmentRepository.findByPatientId(patientId).stream()
                .map(AppointmentResponse::from)
                .toList();
    }

    public List<AppointmentResponse> findByDoctorId(Long doctorId) {
        return appointmentRepository.findByDoctorId(doctorId).stream()
                .map(AppointmentResponse::from)
                .toList();
    }

    @Transactional
    public AppointmentResponse update(Long id, CreateAppointmentRequest request) {
        Appointment existing = getEntity(id);
        existing.setPatientId(request.getPatientId());
        existing.setDoctorId(request.getDoctorId());
        existing.setPatientName(request.getPatientName());
        existing.setDoctorName(request.getDoctorName());
        existing.setAppointmentDateTime(request.getAppointmentDateTime());

        return AppointmentResponse.from(existing);
    }

    @Transactional
    public AppointmentResponse changeStatus(Long id, AppointmentStatus status) {
        Appointment existing = getEntity(id);
        existing.setStatus(status);

        return AppointmentResponse.from(existing);
    }

    @Transactional
    public void delete(Long id) {
        if (!appointmentRepository.existsById(id)) {
            throw AppointmentNotFoundException.forId(id);
        }
        appointmentRepository.deleteById(id);
    }
}
