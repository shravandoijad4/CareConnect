package com.careconnect.patient_service.provisioning;

public record NewClinic(String slug,
                        String name,
                        String adminEmail,
                        String adminName,
                        String adminPassword) {
}
