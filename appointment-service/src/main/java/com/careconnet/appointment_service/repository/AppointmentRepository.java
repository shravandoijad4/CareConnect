package com.careconnet.appointment_service.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.careconnet.appointment_service.dto.AppointmentStatsResponse;
import com.careconnet.appointment_service.entity.Appointment;

/**
 * Every method here takes the caller's clinic id, which comes from the signed token.
 * There is deliberately no unscoped finder: a read without a clinic is a cross-tenant read.
 */
public interface AppointmentRepository
        extends JpaRepository<Appointment, Long>, JpaSpecificationExecutor<Appointment> {

    Optional<Appointment> findByIdAndClinicId(Long id, Long clinicId);

    /** One row, five counts: conditional aggregation instead of five separate count queries. */
    @Query("""
            select new com.careconnet.appointment_service.dto.AppointmentStatsResponse(
                count(a),
                count(case when a.status = com.careconnet.appointment_service.entity.AppointmentStatus.SCHEDULED then 1 end),
                count(case when a.status = com.careconnet.appointment_service.entity.AppointmentStatus.COMPLETED then 1 end),
                count(case when a.status = com.careconnet.appointment_service.entity.AppointmentStatus.RESCHEDULED then 1 end),
                count(case when a.status = com.careconnet.appointment_service.entity.AppointmentStatus.CANCELLED then 1 end))
            from Appointment a
            where a.clinicId = :clinicId
            """)
    AppointmentStatsResponse stats(@Param("clinicId") Long clinicId);
}
