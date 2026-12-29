package com.careconnect.patient_service.dto;

public record PatientStatsResponse(long total, long assigned, long unassigned, long mine) {
}
