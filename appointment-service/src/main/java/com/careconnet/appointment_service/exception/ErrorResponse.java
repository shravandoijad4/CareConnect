package com.careconnet.appointment_service.exception;

import java.time.Instant;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

public record ErrorResponse(
        Instant timestamp,
        int status,
        String error,
        String message,
        String path,

        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, String> fieldErrors) {

    public static ErrorResponse of(int status, String error, String message, String path) {
        return new ErrorResponse(Instant.now(), status, error, message, path, Map.of());
    }

    public static ErrorResponse validation(int status, String error, String message, String path,
            Map<String, String> fieldErrors) {
        return new ErrorResponse(Instant.now(), status, error, message, path, Map.copyOf(fieldErrors));
    }
}
