package com.careconnet.appointment_service.repository;

import java.time.LocalDateTime;
import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

import com.careconnet.appointment_service.entity.Appointment;
import com.careconnet.appointment_service.entity.AppointmentStatus;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Predicate;

public final class AppointmentSpecifications {

    private static final String WHEN = "appointmentDateTime";
    private static final String CLINIC_ID = "clinicId";

    private AppointmentSpecifications() {
    }

    /**
     * The tenant boundary. Every appointment query composes this first; without it the rest of
     * the predicates are about the right doctor or date in the wrong clinic. The count query
     * Spring derives from the same Specification carries it too, so rows and total agree.
     */
    public static Specification<Appointment> inClinic(Long clinicId) {
        return (root, query, cb) -> cb.equal(root.get(CLINIC_ID), clinicId);
    }

    public static Specification<Appointment> matching(String search) {
        if (search == null || search.isBlank()) {
            return Specification.unrestricted();
        }
        String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
        return (root, query, cb) -> cb.or(
                contains(cb, root.get("patientName"), pattern),
                contains(cb, root.get("doctorName"), pattern));
    }

    public static Specification<Appointment> withStatus(String status) {
        AppointmentStatus wanted = parse(status);
        if (wanted == null) {
            return Specification.unrestricted();
        }
        return (root, query, cb) -> cb.equal(root.get("status"), wanted);
    }

    public static Specification<Appointment> forPatient(Long patientId) {
        if (patientId == null) {
            return Specification.unrestricted();
        }
        return (root, query, cb) -> cb.equal(root.get("patientId"), patientId);
    }

    public static Specification<Appointment> forDoctor(Long doctorId) {
        if (doctorId == null) {
            return Specification.unrestricted();
        }
        return (root, query, cb) -> cb.equal(root.get("doctorId"), doctorId);
    }

    public static Specification<Appointment> between(LocalDateTime from, LocalDateTime to) {
        if (from == null && to == null) {
            return Specification.unrestricted();
        }
        if (to == null) {
            return (root, query, cb) -> cb.greaterThanOrEqualTo(root.<LocalDateTime>get(WHEN), from);
        }
        if (from == null) {
            return (root, query, cb) -> cb.lessThan(root.<LocalDateTime>get(WHEN), to);
        }
        return (root, query, cb) -> cb.and(
                cb.greaterThanOrEqualTo(root.<LocalDateTime>get(WHEN), from),
                cb.lessThan(root.<LocalDateTime>get(WHEN), to));
    }

    private static AppointmentStatus parse(String status) {
        if (status == null || status.isBlank()) {
            return null;
        }
        try {
            return AppointmentStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    private static Predicate contains(CriteriaBuilder cb, Expression<String> field, String pattern) {
        return cb.like(cb.lower(field), pattern);
    }
}
