package com.careconnect.patient_service.service;

import java.util.List;

import org.springframework.stereotype.Service;

import com.careconnect.patient_service.dto.PatientRequest;
import com.careconnect.patient_service.dto.PatientResponse;
import com.careconnect.patient_service.exception.DuplicateEmailException;
import com.careconnect.patient_service.exception.PatientNotFoundException;
import com.careconnect.patient_service.model.Patient;
import com.careconnect.patient_service.repository.PatientRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class PatientService {

    private final PatientRepository patientRepository;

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
        return PatientResponse.from(patientRepository.save(patient));
    }

    public List<PatientResponse> getAll() {
        return patientRepository.findAll().stream()
                .map(PatientResponse::from)
                .toList();
    }

    public PatientResponse getById(Long id) {
        return PatientResponse.from(findOrThrow(id));
    }

    public PatientResponse update(Long id, PatientRequest request) {
        Patient existing = findOrThrow(id);
        existing.setFirstName(request.firstName());
        existing.setLastName(request.lastName());
        existing.setPhone(request.phone());
        existing.setDateOfBirth(request.dateOfBirth());
        existing.setGender(request.gender());
        existing.setBloodGroup(request.bloodGroup());
        return PatientResponse.from(patientRepository.save(existing));
    }

    public void delete(Long id) {
        findOrThrow(id);
        patientRepository.deleteById(id);
    }

    private Patient findOrThrow(Long id) {
        return patientRepository.findById(id)
                .orElseThrow(() -> new PatientNotFoundException(id));
    }
}