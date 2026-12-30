package com.careconnect.patient_service.doctor;

import java.time.LocalDateTime;

import com.careconnect.patient_service.auth.User;
import com.careconnect.patient_service.clinic.Clinic;

import jakarta.persistence.*;
import lombok.*;

/** Professional details of a doctor. Login data (email, password, role) stays on the linked User. */
@Entity
@Table(name = "doctor_profiles", uniqueConstraints = @UniqueConstraint(
        name = "uq_doctor_profiles_clinic_license", columnNames = {"clinic_id", "license_number"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DoctorProfile {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.EAGER, optional = false)
    @JoinColumn(name = "user_id", nullable = false, unique = true, updatable = false)
    private User user;

    @Column(nullable = false)
    private String specialization;

    @Column(nullable = false)
    private String licenseNumber;

    /** LAZY: the clinic is only ever compared, never read back out of a profile. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "clinic_id", nullable = false)
    private Clinic clinic;

    private String phone;
    private String department;
    private Integer yearsExperience;
    private String bio;

    @Column(updatable = false)
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        this.createdAt = LocalDateTime.now();
        this.updatedAt = this.createdAt;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
