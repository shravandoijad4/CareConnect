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
 *   "timestamp": "2026-11-30T10:15:30"
 * }
 */
public record ApiError(
        int status,
        String error,
        String message,
        Map<String, String> fieldErrors,
        LocalDateTime timestamp
) {}
