package com.careconnect.patient_service.audit;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import lombok.RequiredArgsConstructor;

/**
 * Read-only access to the audit trail.
 *
 *   GET /api/audit-logs                                -> latest 100 entries
 *   GET /api/audit-logs?entityType=PATIENT&entityId=5  -> full history of patient 5
 *
 * There is intentionally no POST/PUT/DELETE: audit entries can't be edited via the API.
 * TODO: restrict to admins once authentication is added.
 */
@RestController
@RequestMapping("/api/audit-logs")
@RequiredArgsConstructor
public class AuditLogController {

    private final AuditService auditService;

    @GetMapping
    public List<AuditLogResponse> find(
            @RequestParam(required = false) String entityType,
            @RequestParam(required = false) Long entityId) {
        return auditService.find(entityType, entityId);
    }
}
