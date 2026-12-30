package com.careconnect.patient_service.doctor;

import java.util.List;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnect.patient_service.auth.CurrentUser;
import com.careconnect.patient_service.auth.Role;
import com.careconnect.patient_service.auth.User;
import com.careconnect.patient_service.auth.UserRepository;
import com.careconnect.patient_service.clinic.ClinicRepository;
import com.careconnect.patient_service.exception.DoctorNotFoundException;
import com.careconnect.patient_service.exception.DuplicateLicenseException;
import com.careconnect.patient_service.exception.DuplicateUserEmailException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@Service
@RequiredArgsConstructor
public class DoctorService {

    private final DoctorProfileRepository doctorRepository;
    private final UserRepository userRepository;
    private final ClinicRepository clinicRepository;
    private final PasswordEncoder passwordEncoder;

    /** Creates the login account and the profile in one transaction: both succeed or neither does. */
    @Transactional
    public DoctorResponse create(CreateDoctorRequest request) {
        String email = request.email().trim().toLowerCase();
        String license = request.licenseNumber().trim();
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateUserEmailException();
        }
        if (doctorRepository.existsByLicenseNumber(license)) {
            throw new DuplicateLicenseException();
        }

        User user = userRepository.save(User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.fullName().trim())
                .role(Role.DOCTOR)
                .enabled(true)
                .clinic(clinicRepository.getReferenceById(CurrentUser.requireClinicId()))
                .build());

        DoctorProfile saved = doctorRepository.save(DoctorProfile.builder()
                .user(user)
                .specialization(request.specialization().trim())
                .licenseNumber(license)
                .phone(blankToNull(request.phone()))
                .department(blankToNull(request.department()))
                .yearsExperience(request.yearsExperience())
                .bio(blankToNull(request.bio()))
                .build());
        log.info("Created doctor (id={}, userId={})", saved.getId(), user.getId());
        return DoctorResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<DoctorResponse> list() {
        return doctorRepository.findAll().stream().map(DoctorResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public DoctorResponse get(Long id) {
        return DoctorResponse.from(find(id));
    }

    /** The profile of the logged-in doctor. An ADMIN has no profile, so this is 404 for them. */
    @Transactional(readOnly = true)
    public DoctorResponse getByEmail(String email) {
        User user = userRepository.findByEmail(email).orElseThrow(DoctorNotFoundException::new);
        return DoctorResponse.from(doctorRepository.findByUserId(user.getId()).orElseThrow(DoctorNotFoundException::new));
    }

    @Transactional
    public DoctorResponse update(Long id, UpdateDoctorRequest request) {
        DoctorProfile profile = find(id);
        String license = request.licenseNumber().trim();
        if (doctorRepository.existsByLicenseNumberAndIdNot(license, id)) {
            throw new DuplicateLicenseException();
        }
        profile.getUser().setFullName(request.fullName().trim());
        profile.setSpecialization(request.specialization().trim());
        profile.setLicenseNumber(license);
        profile.setPhone(blankToNull(request.phone()));
        profile.setDepartment(blankToNull(request.department()));
        profile.setYearsExperience(request.yearsExperience());
        profile.setBio(blankToNull(request.bio()));
        return DoctorResponse.from(profile);
    }

    /** Disabled doctors cannot log in. Nothing is deleted. */
    @Transactional
    public DoctorResponse setEnabled(Long id, boolean enabled) {
        DoctorProfile profile = find(id);
        profile.getUser().setEnabled(enabled);
        log.info("Doctor (id={}) enabled={}", id, enabled);
        return DoctorResponse.from(profile);
    }

    private DoctorProfile find(Long id) {
        return doctorRepository.findById(id).orElseThrow(DoctorNotFoundException::new);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
