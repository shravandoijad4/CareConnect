package com.careconnect.patient_service.repository;

import java.util.Locale;

import org.springframework.data.jpa.domain.Specification;

import com.careconnect.patient_service.auth.User;
import com.careconnect.patient_service.doctor.DoctorProfile;
import com.careconnect.patient_service.model.Patient;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;
import jakarta.persistence.criteria.Join;
import jakarta.persistence.criteria.JoinType;
import jakarta.persistence.criteria.Predicate;
import jakarta.persistence.criteria.Root;

public final class PatientSpecifications {

    private static final String DOCTOR = "doctor";
    private static final String USER = "user";
    private static final String CLINIC = "clinic";

    private PatientSpecifications() {
    }

    /**
     * The tenant boundary. Every patient query composes this first; without it the rest of the
     * predicates are about the right doctor in the wrong clinic. Reading clinic.id resolves to
     * the clinic_id column on patients, so this adds a WHERE clause and no join.
     */
    public static Specification<Patient> inClinic(Long clinicId) {
        return (root, query, cb) -> cb.equal(root.get(CLINIC).get("id"), clinicId);
    }

    public static Specification<Patient> visibleTo(String email, boolean admin) {
        if (admin) {
            return Specification.unrestricted();
        }
        return (root, query, cb) -> cb.or(
                cb.isNull(root.get(DOCTOR)),
                cb.equal(userJoin(root).get("email"), email));
    }

    public static Specification<Patient> withFilter(String filter, String email, boolean admin) {
        String requested = filter == null ? "" : filter.trim().toLowerCase(Locale.ROOT);
        return switch (requested) {
            case "assigned" -> (root, query, cb) -> cb.isNotNull(root.get(DOCTOR));
            case "unassigned" -> (root, query, cb) -> cb.isNull(root.get(DOCTOR));
            case "mine" -> admin
                    ? (root, query, cb) -> cb.disjunction()
                    : (root, query, cb) -> cb.equal(userJoin(root).get("email"), email);
            default -> Specification.unrestricted();
        };
    }

    public static Specification<Patient> matching(String search) {
        if (search == null || search.isBlank()) {
            return Specification.unrestricted();
        }
        String pattern = "%" + search.trim().toLowerCase(Locale.ROOT) + "%";
        return (root, query, cb) -> {
            Join<Patient, DoctorProfile> doctor = doctorJoin(root);
            Join<DoctorProfile, User> user = userJoin(root);
            return cb.or(
                    contains(cb, root.get("firstName"), pattern),
                    contains(cb, root.get("lastName"), pattern),
                    contains(cb, root.get("email"), pattern),
                    contains(cb, root.get("phone"), pattern),
                    contains(cb, user.get("fullName"), pattern),
                    contains(cb, doctor.get("department"), pattern));
        };
    }

    private static Predicate contains(CriteriaBuilder cb, Expression<String> field, String pattern) {
        return cb.like(cb.lower(field), pattern);
    }

    @SuppressWarnings("unchecked")
    private static Join<Patient, DoctorProfile> doctorJoin(Root<Patient> root) {
        for (Join<Patient, ?> join : root.getJoins()) {
            if (DOCTOR.equals(join.getAttribute().getName())) {
                return (Join<Patient, DoctorProfile>) join;
            }
        }
        return root.join(DOCTOR, JoinType.LEFT);
    }

    @SuppressWarnings("unchecked")
    private static Join<DoctorProfile, User> userJoin(Root<Patient> root) {
        Join<Patient, DoctorProfile> doctor = doctorJoin(root);
        for (Join<DoctorProfile, ?> join : doctor.getJoins()) {
            if (USER.equals(join.getAttribute().getName())) {
                return (Join<DoctorProfile, User>) join;
            }
        }
        return doctor.join(USER, JoinType.LEFT);
    }
}
