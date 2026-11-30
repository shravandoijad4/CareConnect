package com.careconnect.patient_service.exception;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * The JSON body we send back whenever a request fails.
 *
 * Example:
 * {
 *   "status": 400,
 *   "error": "Bad Request",
 *   "message": "Validation failed",
 *   "fieldErrors": { "email": "Email format is invalid" },
 *   "requestId": "3f2a9c1e-...",
 *   "timestamp": "2026-11-30T10:15:30"
 * }
 *
 * requestId matches the [requestId] in the server logs, so a reported error
 * can be traced to the exact log lines.
 */
public record ApiError(
        int status,
        String error,
        String message,
        Map<String, String> fieldErrors,
        String requestId,
        LocalDateTime timestamp
) {}
