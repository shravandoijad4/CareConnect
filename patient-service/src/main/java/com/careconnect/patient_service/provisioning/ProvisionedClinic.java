package com.careconnect.patient_service.provisioning;

public record ProvisionedClinic(long clinicId,
                                String slug,
                                String name,
                                long adminUserId,
                                String adminEmail) {
}
