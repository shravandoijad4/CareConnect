package com.careconnect.patient_service.provisioning;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record ClinicRegistrationRequest(

        @NotBlank(message = "Clinic name is required")
        @Size(max = 200, message = "Clinic name must be at most 200 characters")
        String clinicName,

        @NotBlank(message = "Clinic address is required")
        @Size(min = 3, max = 63, message = "Clinic address must be 3 to 63 characters")
        @Pattern(regexp = ClinicProvisioningService.SLUG_PATTERN,
                message = "Clinic address must be lowercase letters, digits and single inner hyphens, "
                        + "for example 'sunrise-clinic'")
        String slug,

        @NotBlank(message = "Admin name is required")
        @Size(max = 200, message = "Admin name must be at most 200 characters")
        String adminName,

        @NotBlank(message = "Admin email is required")
        @Email(message = "Email format is invalid")
        @Size(max = 100, message = "Admin email must be at most 100 characters")
        String adminEmail,

        @NotBlank(message = "Admin password is required")
        @Size(min = 8, max = 72, message = "Admin password must be between 8 and 72 characters")
        String adminPassword
) {
    NewClinic toNewClinic() {
        return new NewClinic(slug, clinicName, adminEmail, adminName, adminPassword);
    }
}
