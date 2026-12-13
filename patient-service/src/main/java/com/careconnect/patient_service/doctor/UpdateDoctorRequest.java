package com.careconnect.patient_service.doctor;

import jakarta.validation.constraints.*;

/** Body of PUT /api/doctors/{id}: profile fields and display name. Email and password are not changed here. */
public record UpdateDoctorRequest(

        @NotBlank(message = "Full name is required")
        @Size(max = 100, message = "Full name must be at most 100 characters")
        String fullName,

        @NotBlank(message = "Specialization is required")
        @Size(max = 100, message = "Specialization must be at most 100 characters")
        String specialization,

        @NotBlank(message = "License number is required")
        @Size(max = 50, message = "License number must be at most 50 characters")
        String licenseNumber,

        @Size(max = 30, message = "Phone must be at most 30 characters")
        String phone,

        @Size(max = 100, message = "Department must be at most 100 characters")
        String department,

        @Min(value = 0, message = "Years of experience cannot be negative")
        @Max(value = 80, message = "Years of experience must be at most 80")
        Integer yearsExperience,

        @Size(max = 1000, message = "Bio must be at most 1000 characters")
        String bio
) {}
