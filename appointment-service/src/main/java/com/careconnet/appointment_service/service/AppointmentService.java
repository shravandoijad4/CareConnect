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
import com.careconnet.appointment_service.client.DoctorClient;
import com.careconnet.appointment_service.client.PatientClient;
import com.careconnet.appointment_service.dto.DoctorResponse;
import com.careconnet.appointment_service.dto.PatientResponse;
import com.careconnet.appointment_service.exception.UpstreamException;

import feign.FeignException;


@Service
@Transactional(readOnly = true)
public class AppointmentService {

    private final AppointmentRepository appointmentRepository;
    private final PatientClient patientClient;
    private final DoctorClient doctorClient;

    public AppointmentService(AppointmentRepository appointmentRepository,
                              PatientClient patientClient,
                              DoctorClient doctorClient) {
        this.appointmentRepository = appointmentRepository;
        this.patientClient = patientClient;
        this.doctorClient = doctorClient;
    }

    private String patientName(Long patientId) {
        try {
            PatientResponse patient = patientClient.getPatientById(patientId);
            return patient.firstName() + " " + patient.lastName();
        } catch (FeignException.NotFound e) {
            throw UpstreamException.notFound("patient", patientId);
        } catch (FeignException e) {
            throw UpstreamException.unavailable("patient");
        }
    }

    private String doctorName(Long doctorId) {
        try {
            DoctorResponse doctor = doctorClient.getDoctorById(doctorId);
            return doctor.fullName();
        } catch (FeignException.NotFound e) {
            throw UpstreamException.notFound("doctor", doctorId);
        } catch (FeignException e) {
            throw UpstreamException.unavailable("doctor");
        }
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

        Appointment appointment = new Appointment();

        appointment.setPatientId(request.getPatientId());
        appointment.setDoctorId(request.getDoctorId());
        appointment.setPatientName(patientName(request.getPatientId()));
        appointment.setDoctorName(doctorName(request.getDoctorId()));
        appointment.setAppointmentDateTime(request.getAppointmentDateTime());
        appointment.setStatus(AppointmentStatus.SCHEDULED);

        return AppointmentResponse.from(appointmentRepository.save(appointment));
    }

    public List<AppointmentResponse> getAllAppointments() {
        return appointmentRepository.findAll()
                .stream()
                .map(AppointmentResponse::from)
                .toList();
    }

    public AppointmentResponse findById(Long id) {
        return AppointmentResponse.from(getEntity(id));
    }

    public List<AppointmentResponse> findByPatientId(Long patientId) {
        return appointmentRepository.findByPatientId(patientId)
                .stream()
                .map(AppointmentResponse::from)
                .toList();
    }

    public List<AppointmentResponse> findByDoctorId(Long doctorId) {
        return appointmentRepository.findByDoctorId(doctorId)
                .stream()
                .map(AppointmentResponse::from)
                .toList();
    }

    @Transactional
    public AppointmentResponse update(Long id, CreateAppointmentRequest request) {

        Appointment existing = getEntity(id);

        requireOwnership(existing);

        existing.setPatientId(request.getPatientId());
        existing.setDoctorId(request.getDoctorId());
        existing.setPatientName(patientName(request.getPatientId()));
        existing.setDoctorName(doctorName(request.getDoctorId()));
        existing.setAppointmentDateTime(request.getAppointmentDateTime());

        return AppointmentResponse.from(existing);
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
