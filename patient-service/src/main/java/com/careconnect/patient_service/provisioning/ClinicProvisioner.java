package com.careconnect.patient_service.provisioning;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Component
@Profile(ClinicProvisioner.PROFILE)
@RequiredArgsConstructor
public class ClinicProvisioner implements ApplicationRunner {

    public static final String PROFILE = "provision";

    private final ClinicProvisioningService provisioningService;

    @Value("${app.provision.clinic.slug:}")
    private String slug;

    @Value("${app.provision.clinic.name:}")
    private String clinicName;

    @Value("${app.provision.admin.email:}")
    private String adminEmail;

    @Value("${app.provision.admin.name:Administrator}")
    private String adminName;

    @Value("${app.provision.admin.password:}")
    private String adminPassword;

    @Override
    public void run(ApplicationArguments args) {
        ProvisionedClinic created = provisioningService.provision(
                new NewClinic(slug, clinicName, adminEmail, adminName, adminPassword),
                ClinicProvisioningSource.OPS_SCRIPT);

        log.info("Created clinic id={} slug={} name='{}', DISABLED and awaiting approval",
                created.clinicId(), created.slug(), created.name());
        log.info("Its first admin is user id={} (ADMIN). Nobody can log in until the clinic is approved: "
                + "./scripts/clinics.ps1 -Approve {}", created.adminUserId(), created.slug());
    }
}
