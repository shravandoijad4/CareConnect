package com.careconnet.appointment_service.dto;

public record AppointmentStatsResponse(long total, long scheduled, long completed,
                                       long rescheduled, long cancelled) {
}
