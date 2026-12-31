package com.careconnect.patient_service.auth;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import com.careconnect.patient_service.clinic.ClinicContext;
import com.careconnect.patient_service.doctor.DoctorProfile;
import com.careconnect.patient_service.doctor.DoctorProfileRepository;
import com.careconnect.patient_service.exception.InvalidCredentialsException;

import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
public class AuthService {

    private final UserRepository userRepository;
    private final DoctorProfileRepository doctorProfileRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;

    /**
     * Compared against when the email doesn't exist, so a login for an unknown email takes
     * as long as one for a real email (BCrypt is slow). Without this, response time would
     * reveal which emails have accounts.
     */
    private final String dummyHash;

    public AuthService(UserRepository userRepository,
                       DoctorProfileRepository doctorProfileRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService) {
        this.userRepository = userRepository;
        this.doctorProfileRepository = doctorProfileRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.dummyHash = passwordEncoder.encode("not-a-real-password");
    }

    public LoginResponse login(LoginRequest request) {
        String email = request.email().trim().toLowerCase();
        User user = userRepository.findByEmail(email).orElse(null);

        // Always run exactly one BCrypt comparison, whether or not the user exists.
        boolean passwordOk = passwordEncoder.matches(
                request.password(), user != null ? user.getPasswordHash() : dummyHash);

        if (user == null || !passwordOk || !user.isEnabled() || !user.getClinic().isEnabled()) {
            throw new InvalidCredentialsException();
        }

        log.info("User id={} logged in", user.getId());
        return new LoginResponse(
                jwtService.generateToken(user, doctorProfileId(user)),
                "Bearer",
                jwtService.expiresInSeconds(),
                user.getEmail(),
                user.getFullName(),
                user.getRole());
    }

    /**
     * Two separate units of work on purpose. Finding the user is global (email is the login name
     * and is unique across clinics), but the profile lookup runs inside the user's own clinic so
     * the database's row-level security has a clinic to check it against.
     */
    private Long doctorProfileId(User user) {
        if (user.getRole() != Role.DOCTOR) {
            return null;
        }
        Long clinicId = user.getClinic().getId();
        return ClinicContext.callInClinic(clinicId,
                () -> doctorProfileRepository.findByUserIdAndClinicId(user.getId(), clinicId)
                        .map(DoctorProfile::getId)
                        .orElse(null));
    }
}
