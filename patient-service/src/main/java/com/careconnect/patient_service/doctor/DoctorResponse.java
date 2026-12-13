package com.careconnect.patient_service.doctor;

import java.time.LocalDateTime;

/** What the API returns about a doctor. No password hash. */
public record DoctorResponse(
        Long id,
        Long userId,
        String email,
        String fullName,
        boolean enabled,
        String specialization,
        String licenseNumber,
        String phone,
        String department,
        Integer yearsExperience,
        String bio,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static DoctorResponse from(DoctorProfile p) {
        return new DoctorResponse(
                p.getId(),
                p.getUser().getId(),
                p.getUser().getEmail(),
                p.getUser().getFullName(),
                p.getUser().isEnabled(),
                p.getSpecialization(),
                p.getLicenseNumber(),
                p.getPhone(),
                p.getDepartment(),
                p.getYearsExperience(),
                p.getBio(),
                p.getCreatedAt(),
                p.getUpdatedAt());
    }
}
