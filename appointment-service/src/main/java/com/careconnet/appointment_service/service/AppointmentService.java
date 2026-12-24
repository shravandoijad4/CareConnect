package com.careconnet.appointment_service.service;

import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnet.appointment_service.dto.AppointmentResponse;
import com.careconnet.appointment_service.dto.CreateAppointmentRequest;
import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;
import com.careconnet.appointment_service.exception.AppointmentAccessDeniedException;
import com.careconnet.appointment_service.exception.AppointmentNotFoundException;
import com.careconnet.appointment_service.repository.AppointmentRepository;
import com.careconnet.appointment_service.security.CurrentUser;
import com.careconnet.appointment_service.client.PatientClient;
import com.careconnet.appointment_service.dto.PatientResponse;


@Service
@Transactional(readOnly = true)
public class AppointmentService {

    private final AppointmentRepository appointmentRepository;
    private final PatientClient patientClient;
    public AppointmentService(AppointmentRepository appointmentRepository,
                              PatientClient patientClient) {
        this.appointmentRepository = appointmentRepository;
        this.patientClient = patientClient;
    }

    private AppointmentResponse toResponse(Appointment appointment) {

        PatientResponse patient =
                patientClient.getPatientById(appointment.getPatientId());

        return AppointmentResponse.from(appointment, patient);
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

        if (!CurrentUser.isAdmin() && !isOwnDoctorId(request.getDoctorId())) {
            throw AppointmentAccessDeniedException.notYourself();
        }

        // 1. Fetch patient details from Patient Service
        PatientResponse patient =
                patientClient.getPatientById(request.getPatientId());

        // 2. Create appointment
        Appointment appointment = new Appointment();

        appointment.setPatientId(patient.id());
        appointment.setDoctorId(request.getDoctorId());

        // 3. Use patient name returned by Patient Service
        appointment.setPatientName(
                patient.firstName() + " " + patient.lastName()
        );

        appointment.setDoctorName(request.getDoctorName());
        appointment.setAppointmentDateTime(request.getAppointmentDateTime());
        appointment.setStatus(AppointmentStatus.SCHEDULED);

        // 4. Save appointment
        Appointment saved = appointmentRepository.save(appointment);

        // 5. Return appointment response
        return AppointmentResponse.from(saved, patient);
    }

    public List<AppointmentResponse> getAllAppointments() {
        return appointmentRepository.findAll()
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public AppointmentResponse findById(Long id) {
        return toResponse(getEntity(id));
    }

    public List<AppointmentResponse> findByPatientId(Long patientId) {
        return appointmentRepository.findByPatientId(patientId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    public List<AppointmentResponse> findByDoctorId(Long doctorId) {
        return appointmentRepository.findByDoctorId(doctorId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public AppointmentResponse update(Long id, CreateAppointmentRequest request) {

        Appointment existing = getEntity(id);

        requireOwnership(existing);

        // Fetch updated patient details
        PatientResponse patient =
                patientClient.getPatientById(request.getPatientId());

        existing.setPatientId(patient.id());
        existing.setDoctorId(request.getDoctorId());

        existing.setPatientName(
                patient.firstName() + " " + patient.lastName()
        );

        existing.setDoctorName(request.getDoctorName());
        existing.setAppointmentDateTime(request.getAppointmentDateTime());

        return AppointmentResponse.from(existing, patient);
    }
    @Transactional
    public AppointmentResponse changeStatus(Long id, AppointmentStatus status) {
        Appointment existing = getEntity(id);
        requireOwnership(existing);
        existing.setStatus(status);

        return AppointmentResponse.from(existing);
    }

    private void requireOwnership(Appointment appointment) {
        if (!CurrentUser.isAdmin() && !isOwnDoctorId(appointment.getDoctorId())) {
            throw AppointmentAccessDeniedException.notYourAppointment();
        }
    }

    private boolean isOwnDoctorId(Long doctorId) {
        Long own = CurrentUser.doctorId();
        return own != null && own.equals(doctorId);
    }

    @Transactional
    public void delete(Long id) {
        if (!appointmentRepository.existsById(id)) {
            throw AppointmentNotFoundException.forId(id);
        }
        appointmentRepository.deleteById(id);
    }
}
