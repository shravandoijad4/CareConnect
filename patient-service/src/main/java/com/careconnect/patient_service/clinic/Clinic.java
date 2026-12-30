package com.careconnect.patient_service.clinic;

import java.time.LocalDateTime;

import jakarta.persistence.*;
import lombok.*;

/** One paying clinic. Every tenant-owned row points at exactly one of these. */
@Entity
@Table(name = "clinics")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Clinic {

    public static final String DEFAULT_SLUG = "default";

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    @Column(nullable = false, unique = true, length = 100)
    private String slug;

    @Column(nullable = false)
    private boolean enabled;

    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
