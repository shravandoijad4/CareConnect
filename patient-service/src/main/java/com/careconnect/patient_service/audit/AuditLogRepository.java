package com.careconnect.patient_service.audit;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Spring Data writes the SQL for these methods from their names, e.g.
 * findByEntityTypeAndEntityIdOrderByCreatedAtDesc becomes
 * SELECT * FROM audit_logs WHERE entity_type = ? AND entity_id = ? ORDER BY created_at DESC
 */
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    List<AuditLog> findByEntityTypeAndEntityIdOrderByCreatedAtDesc(String entityType, Long entityId);

    List<AuditLog> findTop100ByOrderByCreatedAtDesc();
}
