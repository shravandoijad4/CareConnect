package com.careconnet.appointment_service.dto;

import com.careconnet.appointment_service.entity.AppointmentStatus;

import jakarta.validation.constraints.NotNull;

public record UpdateStatusRequest(
        @NotNull(message = "status is required") AppointmentStatus status) {
}
