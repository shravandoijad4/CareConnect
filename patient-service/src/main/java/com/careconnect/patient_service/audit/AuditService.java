package com.careconnect.patient_service.audit;

import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.careconnect.patient_service.auth.CurrentUser;
import com.careconnect.patient_service.auth.User;
import com.careconnect.patient_service.auth.UserRepository;
import com.careconnect.patient_service.clinic.ClinicRepository;
import com.careconnect.patient_service.logging.RequestContext;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes and reads the audit trail.
 *
 * Who did it, the request id and the IP address are taken from RequestContext,
 * which RequestLoggingFilter filled in at the start of the request.
 *
 * RequestContext holds the user's database ID (logs must not contain emails).
 * The audit trail is the one place that is MEANT to name the person, so this
 * class turns that id back into an email before saving the row.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository auditLogRepository;
    private final UserRepository userRepository;
    private final ClinicRepository clinicRepository;
    private final JsonMapper jsonMapper;

    /**
     * Saves one audit entry. Called from inside the business transaction, so if
     * the business change is rolled back, the audit entry is rolled back too
     * (and vice versa): we never record something that did not happen.
     */
    @Transactional
    public void record(AuditAction action, String entityType, Long entityId, Map<String, ?> details) {
        AuditLog entry = AuditLog.builder()
                .action(action)
                .entityType(entityType)
                .entityId(entityId)
                .performedBy(performedBy())
                .clinic(clinicRepository.getReferenceById(CurrentUser.requireClinicId()))
                .requestId(RequestContext.requestId())
                .ipAddress(RequestContext.clientIp())
                .details(details == null || details.isEmpty() ? null : jsonMapper.writeValueAsString(details))
                .build();
        auditLogRepository.save(entry);

        // Only ids go to the log file - never patient data (names, emails, ...).
        log.info("AUDIT {} {} id={}", action, entityType, entityId);
    }

    /**
     * Who to name on the audit row.
     *
     * RequestContext.userId() is the logged-in user's database id ("42"), or the words
     * "anonymous" / "system" when no one is logged in. For a real id we look the account
     * up once (by primary key, so it is cheap) and store the email, because a human
     * reading the audit screen needs a name, not a number.
     */
    private String performedBy() {
        String userId = RequestContext.userId();
        if (userId == null || userId.isEmpty() || !userId.chars().allMatch(Character::isDigit)) {
            return userId;  // "anonymous" or "system": there is no account to look up
        }
        return userRepository.findById(Long.valueOf(userId))
                .map(User::getEmail)
                // Account deleted since? Keep the id so the trail still points at someone.
                .orElse("user#" + userId);
    }

    @Transactional(readOnly = true)
    public List<AuditLogResponse> find(String entityType, Long entityId) {
        Long clinicId = CurrentUser.requireClinicId();
        List<AuditLog> rows = (entityType != null && entityId != null)
                ? auditLogRepository.findByClinicIdAndEntityTypeAndEntityIdOrderByCreatedAtDesc(
                        clinicId, entityType, entityId)
                : auditLogRepository.findTop100ByClinicIdOrderByCreatedAtDesc(clinicId);
        return rows.stream().map(this::toResponse).toList();
    }

    private AuditLogResponse toResponse(AuditLog a) {
        return new AuditLogResponse(
                a.getId(),
                a.getAction(),
                a.getEntityType(),
                a.getEntityId(),
                a.getPerformedBy(),
                a.getRequestId(),
                a.getIpAddress(),
                a.getDetails() == null ? null : jsonMapper.readTree(a.getDetails()),
                a.getCreatedAt());
    }
}
