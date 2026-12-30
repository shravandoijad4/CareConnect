package com.careconnect.patient_service.service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnect.patient_service.audit.AuditAction;
import com.careconnect.patient_service.audit.AuditService;
import com.careconnect.patient_service.auth.CurrentUser;
import com.careconnect.patient_service.clinic.ClinicRepository;
import com.careconnect.patient_service.doctor.DoctorProfile;
import com.careconnect.patient_service.doctor.DoctorProfileRepository;
import com.careconnect.patient_service.dto.PageResponse;
import com.careconnect.patient_service.dto.PatientRequest;
import com.careconnect.patient_service.dto.PatientResponse;
import com.careconnect.patient_service.dto.PatientStatsResponse;
import com.careconnect.patient_service.exception.DoctorNotFoundException;
import com.careconnect.patient_service.exception.DoctorProfileMissingException;
import com.careconnect.patient_service.exception.DuplicateEmailException;
import com.careconnect.patient_service.exception.PatientAlreadyAssignedException;
import com.careconnect.patient_service.exception.PatientNotFoundException;
import com.careconnect.patient_service.model.Patient;
import com.careconnect.patient_service.repository.PatientRepository;
import com.careconnect.patient_service.repository.PatientSpecifications;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Business logic for patients.
 *
 * @Transactional: each public method runs as one database transaction, so the
 * patient change and its audit entry are saved together - or not at all.
 *
 * Logging rule: log ids only, never patient data (names, emails, phone numbers).
 * Log files are copied around and read by many people; the audit table is the
 * place where sensitive details are kept.
 */
@Slf4j
@Service
@Transactional
@RequiredArgsConstructor
public class PatientService {

    private static final String ENTITY_TYPE = "PATIENT";
    private static final int MAX_PAGE_SIZE = 100;
    private static final String DEFAULT_SORT_PROPERTY = "lastName";
    private static final String TIE_BREAKER_PROPERTY = "id";
    private static final Set<String> SORTABLE_PROPERTIES = Set.of(
            "id", "firstName", "lastName", "email", "phone",
            "dateOfBirth", "gender", "bloodGroup", "createdAt", "updatedAt");

    private final PatientRepository patientRepository;
    private final AuditService auditService;
    private final DoctorProfileRepository doctorProfileRepository;
    private final ClinicRepository clinicRepository;

    public PatientResponse create(PatientRequest request, String userEmail, boolean admin) {
        Long clinicId = CurrentUser.requireClinicId();
        if (patientRepository.existsByEmailAndClinicId(request.email(), clinicId)) {
            throw new DuplicateEmailException(request.email());
        }
        Patient patient = Patient.builder()
                .firstName(request.firstName())
                .lastName(request.lastName())
                .email(request.email())
                .phone(request.phone())
                .dateOfBirth(request.dateOfBirth())
                .gender(request.gender())
                .bloodGroup(request.bloodGroup())
                .doctor(admin ? doctorForAdmin(request.doctorId(), clinicId) : ownProfile(userEmail, clinicId))
                .clinic(clinicRepository.getReferenceById(clinicId))
                .build();
        Patient saved = patientRepository.save(patient);

        auditService.record(AuditAction.CREATE, ENTITY_TYPE, saved.getId(), null);
        log.info("Created patient id={}", saved.getId());
        return PatientResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public PageResponse<PatientResponse> getAll(String userEmail, boolean admin,
                                                String search, String filter,
                                                int page, int size, String sort) {
        Specification<Patient> spec = Specification.allOf(
                PatientSpecifications.inClinic(CurrentUser.requireClinicId()),
                PatientSpecifications.visibleTo(userEmail, admin),
                PatientSpecifications.withFilter(filter, userEmail, admin),
                PatientSpecifications.matching(search));
        Page<Patient> found = patientRepository.findAll(spec, pageable(page, size, sort));
        log.debug("Listed patients page={} size={} returned={} total={}",
                found.getNumber(), found.getSize(), found.getNumberOfElements(), found.getTotalElements());
        return PageResponse.from(found, PatientResponse::from);
    }

    @Transactional(readOnly = true)
    public PatientStatsResponse stats(String userEmail, boolean admin) {
        Long clinicId = CurrentUser.requireClinicId();
        PatientStatsResponse stats = admin
                ? patientRepository.statsForAdmin(clinicId)
                : patientRepository.statsForDoctor(clinicId, userEmail);
        log.debug("Patient stats total={} assigned={} unassigned={} mine={}",
                stats.total(), stats.assigned(), stats.unassigned(), stats.mine());
        return stats;
    }

    public PatientResponse getById(Long id, String userEmail, boolean admin) {
        // Doctor may read own OR unassigned; another doctor's patient looks like a missing id,
        // and so does any patient of another clinic, for anyone.
        Long clinicId = CurrentUser.requireClinicId();
        Patient patient = (admin
                ? patientRepository.findByIdAndClinicId(id, clinicId)
                : patientRepository.findOwnOrUnassignedById(id, clinicId, userEmail))
                .orElseThrow(() -> new PatientNotFoundException(id));
        // Healthcare rule of thumb: record who *looked at* a patient record, not just who changed it.
        auditService.record(AuditAction.VIEW, ENTITY_TYPE, id, null);
        return PatientResponse.from(patient);
    }

    public PatientResponse update(Long id, PatientRequest request, String userEmail, boolean admin) {
        Long clinicId = CurrentUser.requireClinicId();
        Patient existing = findVisibleOrThrow(id, clinicId, userEmail, admin);
        Map<String, Object> before = snapshot(existing);

        existing.setFirstName(request.firstName());
        existing.setLastName(request.lastName());
        existing.setPhone(request.phone());
        existing.setDateOfBirth(request.dateOfBirth());
        existing.setGender(request.gender());
        existing.setBloodGroup(request.bloodGroup());
        if (admin) { // a DOCTOR can never reassign; null from an ADMIN means unassign
            existing.setDoctor(doctorForAdmin(request.doctorId(), clinicId));
        }
        Patient saved = patientRepository.saveAndFlush(existing); // flush so updatedAt is set now

        Map<String, Object> changes = diff(before, snapshot(saved));
        auditService.record(AuditAction.UPDATE, ENTITY_TYPE, id,
                changes.isEmpty() ? null : Map.of("changes", changes));
        log.info("Updated patient id={} changedFields={}", id, changes.keySet());
        return PatientResponse.from(saved);
    }

    /**
     * A doctor takes an unassigned patient. One atomic conditional UPDATE decides the winner,
     * so two doctors claiming at once can never both succeed.
     */
    public PatientResponse claim(Long id, String userEmail) {
        Long clinicId = CurrentUser.requireClinicId();
        DoctorProfile me = ownProfile(userEmail, clinicId);
        int rows = patientRepository.claim(id, clinicId, me, LocalDateTime.now());
        if (rows == 0) {
            Patient current = patientRepository.findByIdAndClinicId(id, clinicId).orElse(null);
            if (current != null && current.getDoctor() != null
                    && Objects.equals(current.getDoctor().getId(), me.getId())) {
                return PatientResponse.from(current); // already mine: idempotent success
            }
            // Missing or owned by someone else: same answer, do not reveal which doctor.
            throw new PatientAlreadyAssignedException();
        }
        Patient claimed = findOrThrow(id, clinicId); // reload: the bulk update bypassed the persistence context
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("old", null);
        change.put("new", me.getId());
        auditService.record(AuditAction.UPDATE, ENTITY_TYPE, id, Map.of("changes", Map.of("doctorId", change)));
        log.info("Patient id={} claimed by doctorId={}", id, me.getId());
        return PatientResponse.from(claimed);
    }

    public void delete(Long id) {
        Patient existing = findOrThrow(id, CurrentUser.requireClinicId());
        patientRepository.delete(existing);

        // Keep a copy of what was deleted, so it can be traced (or restored) later.
        auditService.record(AuditAction.DELETE, ENTITY_TYPE, id, Map.of("deletedRecord", snapshot(existing)));
        log.info("Deleted patient id={}", id);
    }

    /** Used by update. Admin: any patient. Doctor: only OWN patients (unassigned must be claimed first); others look like a missing id. */
    private Patient findVisibleOrThrow(Long id, Long clinicId, String userEmail, boolean admin) {
        return (admin
                ? patientRepository.findByIdAndClinicId(id, clinicId)
                : patientRepository.findByIdAndClinicIdAndDoctorUserEmail(id, clinicId, userEmail))
                .orElseThrow(() -> new PatientNotFoundException(id));
    }

    /** The profile of the logged-in doctor; never taken from the request. */
    private DoctorProfile ownProfile(String userEmail, Long clinicId) {
        return doctorProfileRepository.findByUserEmailAndClinicId(userEmail, clinicId)
                .orElseThrow(DoctorProfileMissingException::new);
    }

    /** Admin-supplied doctor id: null = unassigned, otherwise the doctor must exist in the admin's own clinic. */
    private DoctorProfile doctorForAdmin(Long doctorId, Long clinicId) {
        return doctorId == null ? null
                : doctorProfileRepository.findByIdAndClinicId(doctorId, clinicId)
                        .orElseThrow(DoctorNotFoundException::new);
    }

    private Patient findOrThrow(Long id, Long clinicId) {
        return patientRepository.findByIdAndClinicId(id, clinicId)
                .orElseThrow(() -> new PatientNotFoundException(id));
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

    /** The patient's editable fields as a map, used to compare before/after. */
    private static Map<String, Object> snapshot(Patient p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("firstName", p.getFirstName());
        m.put("lastName", p.getLastName());
        m.put("email", p.getEmail());
        m.put("phone", p.getPhone());
        m.put("dateOfBirth", p.getDateOfBirth());
        m.put("gender", p.getGender());
        m.put("bloodGroup", p.getBloodGroup());
        m.put("doctorId", p.getDoctor() == null ? null : p.getDoctor().getId()); // id only
        return m;
    }

    /** Returns only the fields whose value changed, as {field: {old: ..., new: ...}}. */
    private static Map<String, Object> diff(Map<String, Object> before, Map<String, Object> after) {
        Map<String, Object> changes = new LinkedHashMap<>();
        before.forEach((field, oldValue) -> {
            Object newValue = after.get(field);
            if (!Objects.equals(oldValue, newValue)) {
                Map<String, Object> change = new LinkedHashMap<>();
                change.put("old", oldValue);
                change.put("new", newValue);
                changes.put(field, change);
            }
        });
        return changes;
    }
}
