
package com.careconnet.appointment_service.dto;

import java.time.LocalDate;
import java.time.LocalDateTime;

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
        LocalDateTime updatedAt,
        Long doctorId,
        String doctorName,
        String department
) {}
