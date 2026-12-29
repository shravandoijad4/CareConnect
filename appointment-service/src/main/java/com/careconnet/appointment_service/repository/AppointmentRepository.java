package com.careconnet.appointment_service.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;

import com.careconnet.appointment_service.dto.AppointmentStatsResponse;
import com.careconnet.appointment_service.entity.Appointment;

public interface AppointmentRepository
        extends JpaRepository<Appointment, Long>, JpaSpecificationExecutor<Appointment> {

    /** One row, five counts: conditional aggregation instead of five separate count queries. */
    @Query("""
            select new com.careconnet.appointment_service.dto.AppointmentStatsResponse(
                count(a),
                count(case when a.status = com.careconnet.appointment_service.entity.AppointmentStatus.SCHEDULED then 1 end),
                count(case when a.status = com.careconnet.appointment_service.entity.AppointmentStatus.COMPLETED then 1 end),
                count(case when a.status = com.careconnet.appointment_service.entity.AppointmentStatus.RESCHEDULED then 1 end),
                count(case when a.status = com.careconnet.appointment_service.entity.AppointmentStatus.CANCELLED then 1 end))
            from Appointment a
            """)
    AppointmentStatsResponse stats();
}
