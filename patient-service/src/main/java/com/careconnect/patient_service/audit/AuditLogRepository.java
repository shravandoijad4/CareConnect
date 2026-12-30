package com.careconnect.patient_service.audit;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data writes the SQL for these methods from their names, e.g.
 * findByClinicIdAndEntityTypeAndEntityIdOrderByCreatedAtDesc becomes
 * SELECT * FROM audit_logs WHERE clinic_id = ? AND entity_type = ? AND entity_id = ?
 * ORDER BY created_at DESC
 */
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    List<AuditLog> findByClinicIdAndEntityTypeAndEntityIdOrderByCreatedAtDesc(
            Long clinicId, String entityType, Long entityId);

    List<AuditLog> findTop100ByClinicIdOrderByCreatedAtDesc(Long clinicId);
}
