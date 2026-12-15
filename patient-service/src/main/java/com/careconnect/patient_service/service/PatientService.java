package com.careconnect.patient_service.service;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnect.patient_service.audit.AuditAction;
import com.careconnect.patient_service.audit.AuditService;
import com.careconnect.patient_service.doctor.DoctorProfile;
import com.careconnect.patient_service.doctor.DoctorProfileRepository;
import com.careconnect.patient_service.dto.PatientRequest;
import com.careconnect.patient_service.dto.PatientResponse;
import com.careconnect.patient_service.exception.DoctorNotFoundException;
import com.careconnect.patient_service.exception.DoctorProfileMissingException;
import com.careconnect.patient_service.exception.DuplicateEmailException;
import com.careconnect.patient_service.exception.PatientAlreadyAssignedException;
import com.careconnect.patient_service.exception.PatientNotFoundException;
import com.careconnect.patient_service.model.Patient;
import com.careconnect.patient_service.repository.PatientRepository;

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

    private final PatientRepository patientRepository;
    private final AuditService auditService;
    private final DoctorProfileRepository doctorProfileRepository;

    public PatientResponse create(PatientRequest request, String userEmail, boolean admin) {
        if (patientRepository.existsByEmail(request.email())) {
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
                .doctor(admin ? doctorForAdmin(request.doctorId()) : ownProfile(userEmail))
                .build();
        Patient saved = patientRepository.save(patient);

        auditService.record(AuditAction.CREATE, ENTITY_TYPE, saved.getId(), null);
        log.info("Created patient id={}", saved.getId());
        return PatientResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PatientResponse> getAll(String userEmail, boolean admin) {
        List<Patient> visible = admin ? patientRepository.findAll() : patientRepository.findOwnOrUnassigned(userEmail);
        List<PatientResponse> patients = visible.stream()
                .map(PatientResponse::from)
                .toList();
        log.debug("Listed {} patients", patients.size());
        return patients;
    }

    public PatientResponse getById(Long id, String userEmail, boolean admin) {
        // Doctor may read own OR unassigned; another doctor's patient looks like a missing id.
        Patient patient = (admin ? patientRepository.findById(id) : patientRepository.findOwnOrUnassignedById(id, userEmail))
                .orElseThrow(() -> new PatientNotFoundException(id));
        // Healthcare rule of thumb: record who *looked at* a patient record, not just who changed it.
        auditService.record(AuditAction.VIEW, ENTITY_TYPE, id, null);
        return PatientResponse.from(patient);
    }

    public PatientResponse update(Long id, PatientRequest request, String userEmail, boolean admin) {
        Patient existing = findVisibleOrThrow(id, userEmail, admin);
        Map<String, Object> before = snapshot(existing);

        existing.setFirstName(request.firstName());
        existing.setLastName(request.lastName());
        existing.setPhone(request.phone());
        existing.setDateOfBirth(request.dateOfBirth());
        existing.setGender(request.gender());
        existing.setBloodGroup(request.bloodGroup());
        if (admin) { // a DOCTOR can never reassign; null from an ADMIN means unassign
            existing.setDoctor(doctorForAdmin(request.doctorId()));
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
        DoctorProfile me = ownProfile(userEmail);
        int rows = patientRepository.claim(id, me, LocalDateTime.now());
        if (rows == 0) {
            Patient current = patientRepository.findById(id).orElse(null);
            if (current != null && current.getDoctor() != null
                    && Objects.equals(current.getDoctor().getId(), me.getId())) {
                return PatientResponse.from(current); // already mine: idempotent success
            }
            // Missing or owned by someone else: same answer, do not reveal which doctor.
            throw new PatientAlreadyAssignedException();
        }
        Patient claimed = findOrThrow(id); // reload: the bulk update bypassed the persistence context
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("old", null);
        change.put("new", me.getId());
        auditService.record(AuditAction.UPDATE, ENTITY_TYPE, id, Map.of("changes", Map.of("doctorId", change)));
        log.info("Patient id={} claimed by doctorId={}", id, me.getId());
        return PatientResponse.from(claimed);
    }

    public void delete(Long id) {
        Patient existing = findOrThrow(id);
        patientRepository.delete(existing);

        // Keep a copy of what was deleted, so it can be traced (or restored) later.
        auditService.record(AuditAction.DELETE, ENTITY_TYPE, id, Map.of("deletedRecord", snapshot(existing)));
        log.info("Deleted patient id={}", id);
    }

    /** Used by update. Admin: any patient. Doctor: only OWN patients (unassigned must be claimed first); others look like a missing id. */
    private Patient findVisibleOrThrow(Long id, String userEmail, boolean admin) {
        return (admin ? patientRepository.findById(id) : patientRepository.findByIdAndDoctorUserEmail(id, userEmail))
                .orElseThrow(() -> new PatientNotFoundException(id));
    }

    /** The profile of the logged-in doctor; never taken from the request. */
    private DoctorProfile ownProfile(String userEmail) {
        return doctorProfileRepository.findByUserEmail(userEmail)
                .orElseThrow(DoctorProfileMissingException::new);
    }

    /** Admin-supplied doctor id: null = unassigned, otherwise the doctor must exist. */
    private DoctorProfile doctorForAdmin(Long doctorId) {
        return doctorId == null ? null
                : doctorProfileRepository.findById(doctorId).orElseThrow(DoctorNotFoundException::new);
    }

    private Patient findOrThrow(Long id) {
        return patientRepository.findById(id)
                .orElseThrow(() -> new PatientNotFoundException(id));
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
