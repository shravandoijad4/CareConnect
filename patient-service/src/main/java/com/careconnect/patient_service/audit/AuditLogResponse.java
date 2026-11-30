package com.careconnect.patient_service.audit;

import java.time.LocalDateTime;

import tools.jackson.databind.JsonNode;

/** What GET /api/audit-logs returns for each audit entry. */
public record AuditLogResponse(
        Long id,
        AuditAction action,
        String entityType,
        Long entityId,
        String performedBy,
        String requestId,
        String ipAddress,
        JsonNode details,   // real JSON object in the response, not an escaped string
        LocalDateTime createdAt
) {}
