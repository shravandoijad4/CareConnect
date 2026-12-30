package com.careconnect.patient_service.auth;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnect.patient_service.clinic.ClinicRepository;
import com.careconnect.patient_service.exception.DuplicateUserEmailException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class UserService {

    private final UserRepository userRepository;
    private final ClinicRepository clinicRepository;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public UserResponse createUser(CreateUserRequest request) {
        String email = request.email().trim().toLowerCase(); // login lowercases the typed email, so store it lowercase
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateUserEmailException();
        }

        User user = User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.fullName().trim())
                .role(request.role())
                .enabled(true)
                .clinic(clinicRepository.getReferenceById(CurrentUser.requireClinicId()))
                .build();
        User saved = userRepository.save(user);
        log.info("Created user account (id={}, role={})", saved.getId(), saved.getRole()); // no email or password in logs
        return UserResponse.from(saved);
    }
}
