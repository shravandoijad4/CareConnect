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
        Long clinicId = CurrentUser.requireClinicId();
        String email = request.email().trim().toLowerCase();
        String license = request.licenseNumber().trim();
        // users.email stays globally unique (one person, one login), so this check is not per clinic.
        if (userRepository.existsByEmail(email)) {
            throw new DuplicateUserEmailException();
        }
        if (doctorRepository.existsByLicenseNumberAndClinicId(license, clinicId)) {
            throw new DuplicateLicenseException();
        }

        User user = userRepository.save(User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode(request.password()))
                .fullName(request.fullName().trim())
                .role(Role.DOCTOR)
                .enabled(true)
                .clinic(clinicRepository.getReferenceById(clinicId))
                .build());

        DoctorProfile saved = doctorRepository.save(DoctorProfile.builder()
                .user(user)
                .specialization(request.specialization().trim())
                .licenseNumber(license)
                .phone(blankToNull(request.phone()))
                .department(blankToNull(request.department()))
                .yearsExperience(request.yearsExperience())
                .bio(blankToNull(request.bio()))
                .clinic(clinicRepository.getReferenceById(clinicId))
                .build());
        log.info("Created doctor (id={}, userId={})", saved.getId(), user.getId());
        return DoctorResponse.from(saved);
    }

    @Transactional(readOnly = true)
    public List<DoctorResponse> list() {
        return doctorRepository.findByClinicIdOrderByIdAsc(CurrentUser.requireClinicId())
                .stream().map(DoctorResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public DoctorResponse get(Long id) {
        return DoctorResponse.from(find(id));
    }

    /** The profile of the logged-in doctor. An ADMIN has no profile, so this is 404 for them. */
    @Transactional(readOnly = true)
    public DoctorResponse getByEmail(String email) {
        User user = userRepository.findByEmail(email).orElseThrow(DoctorNotFoundException::new);
        return DoctorResponse.from(doctorRepository
                .findByUserIdAndClinicId(user.getId(), CurrentUser.requireClinicId())
                .orElseThrow(DoctorNotFoundException::new));
    }

    @Transactional
    public DoctorResponse update(Long id, UpdateDoctorRequest request) {
        DoctorProfile profile = find(id);
        String license = request.licenseNumber().trim();
        if (doctorRepository.existsByLicenseNumberAndClinicIdAndIdNot(license, CurrentUser.requireClinicId(), id)) {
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

    /** Another clinic's doctor is reported as missing, never as forbidden. */
    private DoctorProfile find(Long id) {
        return doctorRepository.findByIdAndClinicId(id, CurrentUser.requireClinicId())
                .orElseThrow(DoctorNotFoundException::new);
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
