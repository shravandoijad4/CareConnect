package com.careconnect.patient_service.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.careconnect.patient_service.model.Patient;

public record PatientResponse(
        Long id,
        String firstName,
        String lastName,
        String email,
        String phone,
        LocalDate dateOfBirth,
        String gender,
        String bloodGroup,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static PatientResponse from(Patient p) {
        return new PatientResponse(
                p.getId(),
                p.getFirstName(),
                p.getLastName(),
                p.getEmail(),
                p.getPhone(),
                p.getDateOfBirth(),
                p.getGender(),
                p.getBloodGroup(),
                p.getCreatedAt(),
                p.getUpdatedAt()
        );
    }
}