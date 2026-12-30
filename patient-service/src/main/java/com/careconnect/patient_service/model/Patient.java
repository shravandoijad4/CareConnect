package com.careconnect.patient_service.model;

import java.time.LocalDate;
import java.time.LocalDateTime;

import com.careconnect.patient_service.clinic.Clinic;
import com.careconnect.patient_service.doctor.DoctorProfile;

import jakarta.persistence.*;
import lombok.*;

@Entity
@Table(name = "patients", uniqueConstraints = @UniqueConstraint(
        name = "uq_patients_clinic_email", columnNames = {"clinic_id", "email"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Patient {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false)
    private String firstName;

    @Column(nullable = false)
    private String lastName;

    @Column(nullable = false)
    private String email;

    private String phone;
    private LocalDate dateOfBirth;
    private String gender;
    private String bloodGroup;

    /** LAZY: nothing reads the clinic off a patient, and the filter predicate uses the clinic_id column directly. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "clinic_id", nullable = false)
    private Clinic clinic;

    /** The doctor responsible for this patient; null = unassigned (visible to ADMIN and any DOCTOR, who can claim it). */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "doctor_id")
    private DoctorProfile doctor;

    @Column(updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        this.createdAt = LocalDateTime.now();
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}