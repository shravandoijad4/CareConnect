package com.careconnect.patient_service.doctor;

import jakarta.validation.constraints.*;

/** Body of POST /api/doctors: login details plus the professional profile. The role is always DOCTOR. */
public record CreateDoctorRequest(

        @NotBlank(message = "Email is required")
        @Email(message = "Email format is invalid")
        String email,

        @NotBlank(message = "Password is required")
        @Size(min = 8, max = 72, message = "Password must be between 8 and 72 characters")
        String password,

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
