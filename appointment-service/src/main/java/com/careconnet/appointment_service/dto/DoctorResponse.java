package com.careconnet.appointment_service.dto;

public record DoctorResponse(
        Long id,
        String fullName,
        boolean enabled,
        String specialization,
        String department
) {}
