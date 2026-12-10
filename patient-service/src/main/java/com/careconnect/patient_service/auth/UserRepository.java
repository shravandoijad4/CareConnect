package com.careconnect.patient_service.auth;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

public interface UserRepository extends JpaRepository<User, Long> {

    /** Used at login: find the account by the email the person typed. */
    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);
}
