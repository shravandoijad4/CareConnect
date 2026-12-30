package com.careconnet.appointment_service.service;

import java.time.LocalDateTime;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnet.appointment_service.dto.AppointmentResponse;
import com.careconnet.appointment_service.dto.AppointmentStatsResponse;
import com.careconnet.appointment_service.dto.CreateAppointmentRequest;
import com.careconnet.appointment_service.dto.PageResponse;
import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;
import com.careconnet.appointment_service.exception.AppointmentAccessDeniedException;
import com.careconnet.appointment_service.exception.AppointmentNotFoundException;
import com.careconnet.appointment_service.repository.AppointmentRepository;
import com.careconnet.appointment_service.repository.AppointmentSpecifications;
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

    private static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_SORT_PROPERTY = "appointmentDateTime";
    private static final String TIE_BREAKER_PROPERTY = "id";
    private static final Set<String> SORTABLE_PROPERTIES = Set.of(
            "id", "appointmentDateTime", "status",
            "patientName", "doctorName", "patientId", "doctorId");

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
     * Loads the managed entity inside the caller's clinic. Kept private: callers outside the
     * service get DTOs, while update/changeStatus need the real entity so dirty checking
     * persists changes. Another clinic's id is a missing id, never a forbidden one.
     */
    private Appointment getEntity(Long id, Long clinicId) {
        return appointmentRepository.findByIdAndClinicId(id, clinicId)
                .orElseThrow(() -> AppointmentNotFoundException.forId(id));
    }

    @Transactional
    public AppointmentResponse createAppointment(CreateAppointmentRequest request) {

        Long clinicId = CurrentUser.requireClinicId();

        if (!CurrentUser.isAdmin() && !isOwnDoctorId(request.getDoctorId())) {
            throw AppointmentAccessDeniedException.notYourself();
        }

        Appointment appointment = new Appointment();

        appointment.setClinicId(clinicId);
        appointment.setPatientId(request.getPatientId());
        appointment.setDoctorId(request.getDoctorId());
        appointment.setPatientName(patientName(request.getPatientId()));
        appointment.setDoctorName(doctorName(request.getDoctorId()));
        appointment.setAppointmentDateTime(request.getAppointmentDateTime());
        appointment.setStatus(AppointmentStatus.SCHEDULED);

        return AppointmentResponse.from(appointmentRepository.save(appointment));
    }

    public PageResponse<AppointmentResponse> getAll(String search, String status,
                                                    Long patientId, Long doctorId,
                                                    LocalDateTime from, LocalDateTime to,
                                                    int page, int size, String sort) {
        Specification<Appointment> spec = Specification.allOf(
                AppointmentSpecifications.inClinic(CurrentUser.requireClinicId()),
                AppointmentSpecifications.matching(search),
                AppointmentSpecifications.withStatus(status),
                AppointmentSpecifications.forPatient(patientId),
                AppointmentSpecifications.forDoctor(doctorId),
                AppointmentSpecifications.between(effectiveFrom(from, sort), to));
        Page<Appointment> found = appointmentRepository.findAll(spec, pageable(page, size, sort));
        return PageResponse.from(found, AppointmentResponse::from);
    }

    public AppointmentStatsResponse stats() {
        return appointmentRepository.stats(CurrentUser.requireClinicId());
    }

    public AppointmentResponse findById(Long id) {
        return AppointmentResponse.from(getEntity(id, CurrentUser.requireClinicId()));
    }

    /**
     * Upcoming-first default: with no from and no sort the window starts at now, so page 1 is
     * today and the days ahead instead of the oldest history. Either parameter means the caller
     * asked for something specific, so the implicit start is dropped.
     */
    private static LocalDateTime effectiveFrom(LocalDateTime from, String sort) {
        if (from != null) {
            return from;
        }
        return sort == null || sort.isBlank() ? LocalDateTime.now() : null;
    }

    /** Page size is clamped here, and id is appended to the sort so tied rows cannot repeat or vanish across pages. */
    private static Pageable pageable(int page, int size, String sort) {
        Sort requested = sortOrDefault(sort);
        Sort stable = requested.getOrderFor(TIE_BREAKER_PROPERTY) == null
                ? requested.and(Sort.by(Sort.Order.asc(TIE_BREAKER_PROPERTY)))
                : requested;
        return PageRequest.of(Math.max(page, 0), Math.clamp(size, 1, MAX_PAGE_SIZE), stable);
    }

    private static Sort sortOrDefault(String sort) {
        if (sort == null || sort.isBlank()) {
            return Sort.by(Sort.Direction.ASC, DEFAULT_SORT_PROPERTY);
        }
        String[] parts = sort.split(",");
        String property = parts[0].trim();
        if (!SORTABLE_PROPERTIES.contains(property)) {
            return Sort.by(Sort.Direction.ASC, DEFAULT_SORT_PROPERTY);
        }
        Sort.Direction direction = parts.length > 1 && "desc".equalsIgnoreCase(parts[1].trim())
                ? Sort.Direction.DESC
                : Sort.Direction.ASC;
        return Sort.by(direction, property);
    }

    @Transactional
    public AppointmentResponse update(Long id, CreateAppointmentRequest request) {

        Appointment existing = getEntity(id, CurrentUser.requireClinicId());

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
        Appointment existing = getEntity(id, CurrentUser.requireClinicId());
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
        appointmentRepository.delete(getEntity(id, CurrentUser.requireClinicId()));
    }
}
