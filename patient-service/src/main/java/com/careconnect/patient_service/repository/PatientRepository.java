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

/**
 * Every method here takes the caller's clinic id, which comes from the signed token.
 * There is deliberately no unscoped finder: a read without a clinic is a cross-tenant read.
 */
public interface PatientRepository extends JpaRepository<Patient, Long>, JpaSpecificationExecutor<Patient> {

    Optional<Patient> findByIdAndClinicId(Long id, Long clinicId);

    /** Per clinic, because V9 made patients.email unique per clinic: the same email may exist in another clinic. */
    boolean existsByEmailAndClinicId(String email, Long clinicId);

    /** One patient, only if it belongs to the doctor with this login email (used by update: own only). */
    Optional<Patient> findByIdAndClinicIdAndDoctorUserEmail(Long id, Long clinicId, String email);

    /**
     * One patient, only if it is unassigned or belongs to the doctor with this login email.
     * LEFT joins are required: a derived query would use inner joins and silently drop rows
     * where doctor_id is NULL.
     */
    @Query("""
            select p from Patient p
            left join p.doctor d
            left join d.user u
            where p.id = :id and p.clinic.id = :clinicId and (p.doctor is null or u.email = :email)
            """)
    Optional<Patient> findOwnOrUnassignedById(@Param("id") Long id,
                                              @Param("clinicId") Long clinicId,
                                              @Param("email") String email);

    /** One row, four counts: conditional aggregation instead of four separate count queries. */
    @Query("""
            select new com.careconnect.patient_service.dto.PatientStatsResponse(
                count(p),
                count(case when p.doctor is not null then 1 end),
                count(case when p.doctor is null then 1 end),
                0L)
            from Patient p
            where p.clinic.id = :clinicId
            """)
    PatientStatsResponse statsForAdmin(@Param("clinicId") Long clinicId);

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
            where p.clinic.id = :clinicId and (p.doctor is null or u.email = :email)
            """)
    PatientStatsResponse statsForDoctor(@Param("clinicId") Long clinicId, @Param("email") String email);

    /**
     * Atomic claim: ONE conditional UPDATE. The database row lock makes concurrent claimers
     * take turns; the loser re-checks "doctor_id is null", finds it false and updates 0 rows.
     * A bulk UPDATE skips @PreUpdate, so updatedAt is set here explicitly.
     * The clinic is part of the WHERE clause: without it this one statement would reassign
     * another clinic's patient without ever reading it.
     * Returns rows affected: 1 = claimed, 0 = not claimable (missing, other clinic, or already assigned).
     */
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("""
            update Patient p set p.doctor = :doctor, p.updatedAt = :now
            where p.id = :id and p.clinic.id = :clinicId and p.doctor is null
            """)
    int claim(@Param("id") Long id,
              @Param("clinicId") Long clinicId,
              @Param("doctor") DoctorProfile doctor,
              @Param("now") LocalDateTime now);
}
