package com.careconnect.patient_service.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnect.patient_service.audit.AuditAction;
import com.careconnect.patient_service.audit.AuditService;
import com.careconnect.patient_service.dto.PatientRequest;
import com.careconnect.patient_service.dto.PatientResponse;
import com.careconnect.patient_service.exception.DuplicateEmailException;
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

    public PatientResponse create(PatientRequest request) {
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
                .build();
        Patient saved = patientRepository.save(patient);

        auditService.record(AuditAction.CREATE, ENTITY_TYPE, saved.getId(), null);
        log.info("Created patient id={}", saved.getId());
        return PatientResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<PatientResponse> getAll() {
        List<PatientResponse> patients = patientRepository.findAll().stream()
                .map(PatientResponse::from)
                .toList();
        log.debug("Listed {} patients", patients.size());
        return patients;
    }

    public PatientResponse getById(Long id) {
        Patient patient = findOrThrow(id);
        // Healthcare rule of thumb: record who *looked at* a patient record, not just who changed it.
        auditService.record(AuditAction.VIEW, ENTITY_TYPE, id, null);
        return PatientResponse.from(patient);
    }

    public PatientResponse update(Long id, PatientRequest request) {
        Patient existing = findOrThrow(id);
        Map<String, Object> before = snapshot(existing);

        existing.setFirstName(request.firstName());
        existing.setLastName(request.lastName());
        existing.setPhone(request.phone());
        existing.setDateOfBirth(request.dateOfBirth());
        existing.setGender(request.gender());
        existing.setBloodGroup(request.bloodGroup());
        Patient saved = patientRepository.saveAndFlush(existing); // flush so updatedAt is set now

        Map<String, Object> changes = diff(before, snapshot(saved));
        auditService.record(AuditAction.UPDATE, ENTITY_TYPE, id,
                changes.isEmpty() ? null : Map.of("changes", changes));
        log.info("Updated patient id={} changedFields={}", id, changes.keySet());
        return PatientResponse.from(saved);
    }

    public void delete(Long id) {
        Patient existing = findOrThrow(id);
        patientRepository.delete(existing);

        // Keep a copy of what was deleted, so it can be traced (or restored) later.
        auditService.record(AuditAction.DELETE, ENTITY_TYPE, id, Map.of("deletedRecord", snapshot(existing)));
        log.info("Deleted patient id={}", id);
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
