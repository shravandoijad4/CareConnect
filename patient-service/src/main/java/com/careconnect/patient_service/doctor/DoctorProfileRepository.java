package com.careconnect.patient_service.doctor;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DoctorProfileRepository extends JpaRepository<DoctorProfile, Long> {

    /**
     * Login only: AuthService runs before any token exists, so there is no clinic to scope by.
     * The user has already been found by their globally unique email, and a profile belongs to
     * the same clinic as its user. Every call made while handling an authenticated request uses
     * one of the clinic-scoped methods below.
     */
    Optional<DoctorProfile> findByUserId(Long userId);

    Optional<DoctorProfile> findByIdAndClinicId(Long id, Long clinicId);

    Optional<DoctorProfile> findByUserIdAndClinicId(Long userId, Long clinicId);

    Optional<DoctorProfile> findByUserEmailAndClinicId(String email, Long clinicId);

    List<DoctorProfile> findByClinicIdOrderByIdAsc(Long clinicId);

    /** Per clinic, because V9 made doctor_profiles.license_number unique per clinic. */
    boolean existsByLicenseNumberAndClinicId(String licenseNumber, Long clinicId);

    boolean existsByLicenseNumberAndClinicIdAndIdNot(String licenseNumber, Long clinicId, Long id);
}
