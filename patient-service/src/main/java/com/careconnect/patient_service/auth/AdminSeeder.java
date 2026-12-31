package com.careconnect.patient_service.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import com.careconnect.patient_service.clinic.Clinic;
import com.careconnect.patient_service.clinic.ClinicContext;
import com.careconnect.patient_service.clinic.ClinicRepository;
import com.careconnect.patient_service.provisioning.ClinicProvisioner;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Creates the first admin account on startup, so there is someone who can log in.
 *
 * Runs only when the users table is empty and ADMIN_EMAIL / ADMIN_PASSWORD are set in the
 * environment. The password is hashed before saving and never logged. It lives in the
 * environment (not in a migration) so it is never committed to git.
 */
@Slf4j
@Component
@Profile("!" + ClinicProvisioner.PROFILE)
@RequiredArgsConstructor
public class AdminSeeder implements ApplicationRunner {

    private static final int MIN_PASSWORD_LENGTH = 8;

    private final UserRepository userRepository;
    private final ClinicRepository clinicRepository;
    private final PasswordEncoder passwordEncoder;

    @Value("${app.admin.email:}")
    private String adminEmail;

    @Value("${app.admin.password:}")
    private String adminPassword;

    @Value("${app.admin.name:Administrator}")
    private String adminName;

    @Override
    public void run(ApplicationArguments args) {
        if (userRepository.count() > 0) {
            return; // already set up
        }
        if (adminEmail.isBlank() || adminPassword.isBlank()) {
            log.warn("No users exist and ADMIN_EMAIL / ADMIN_PASSWORD are not set: nobody will be able to log in");
            return;
        }
        if (adminPassword.length() < MIN_PASSWORD_LENGTH) {
            throw new IllegalStateException("ADMIN_PASSWORD must be at least " + MIN_PASSWORD_LENGTH + " characters");
        }

        Clinic clinic = clinicRepository.findBySlug(Clinic.DEFAULT_SLUG)
                .orElseThrow(() -> new IllegalStateException(
                        "Clinic '" + Clinic.DEFAULT_SLUG + "' is missing: refusing to seed an admin with no clinic"));

        User admin = User.builder()
                .email(adminEmail.trim().toLowerCase()) // login lowercases the typed email, so store it lowercase
                .passwordHash(passwordEncoder.encode(adminPassword))
                .fullName(adminName)
                .role(Role.ADMIN)
                .enabled(true)
                .clinic(clinic)
                .build();
        ClinicContext.runInClinic(clinic.getId(), () -> userRepository.save(admin));
        log.info("Created first admin account (id={}, clinicId={})", admin.getId(), clinic.getId());
    }
}
