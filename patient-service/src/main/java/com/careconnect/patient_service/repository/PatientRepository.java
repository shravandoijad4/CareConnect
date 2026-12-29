package com.careconnect.patient_service.repository;

import java.time.LocalDateTime;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.careconnect.patient_service.doctor.DoctorProfile;
import com.careconnect.patient_service.dto.PatientStatsResponse;
import com.careconnect.patient_service.model.Patient;

public interface PatientRepository extends JpaRepository<Patient, Long>, JpaSpecificationExecutor<Patient> {

    Optional<Patient> findByEmail(String email);

    boolean existsByEmail(String email);

    /** One patient, only if it belongs to the doctor with this login email (used by update: own only). */
    Optional<Patient> findByIdAndDoctorUserEmail(Long id, String email);

    /**
     * One patient, only if it is unassigned or belongs to the doctor with this login email.
     * LEFT joins are required: a derived query would use inner joins and silently drop rows
     * where doctor_id is NULL.
     */
    @Query("""
            select p from Patient p
            left join p.doctor d
            left join d.user u
            where p.id = :id and (p.doctor is null or u.email = :email)
            """)
    Optional<Patient> findOwnOrUnassignedById(@Param("id") Long id, @Param("email") String email);

    /** One row, four counts: conditional aggregation instead of four separate count queries. */
    @Query("""
            select new com.careconnect.patient_service.dto.PatientStatsResponse(
                count(p),
                count(case when p.doctor is not null then 1 end),
                count(case when p.doctor is null then 1 end),
                0L)
            from Patient p
            """)
    PatientStatsResponse statsForAdmin();

    /** Same four counts, over the doctor's visible set only (own plus unassigned). */
    @Query("""
            select new com.careconnect.patient_service.dto.PatientStatsResponse(
                count(p),
                count(case when p.doctor is not null then 1 end),
                count(case when p.doctor is null then 1 end),
                count(case when u.email = :email then 1 end))
            from Patient p
            left join p.doctor d
            left join d.user u
            where p.doctor is null or u.email = :email
            """)
    PatientStatsResponse statsForDoctor(@Param("email") String email);

    /**
     * Atomic claim: ONE conditional UPDATE. The database row lock makes concurrent claimers
     * take turns; the loser re-checks "doctor_id is null", finds it false and updates 0 rows.
     * A bulk UPDATE skips @PreUpdate, so updatedAt is set here explicitly.
     * Returns rows affected: 1 = claimed, 0 = not claimable (missing or already assigned).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("update Patient p set p.doctor = :doctor, p.updatedAt = :now where p.id = :id and p.doctor is null")
    int claim(@Param("id") Long id, @Param("doctor") DoctorProfile doctor, @Param("now") LocalDateTime now);
}
