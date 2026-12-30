package com.careconnect.patient_service.clinic;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface ClinicRepository extends JpaRepository<Clinic, Long> {

    Optional<Clinic> findBySlug(String slug);
}
