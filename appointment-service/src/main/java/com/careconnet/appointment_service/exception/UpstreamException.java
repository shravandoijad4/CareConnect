package com.careconnet.appointment_service.exception;

import org.springframework.http.HttpStatus;

public class UpstreamException extends RuntimeException {

    private final HttpStatus status;

    private UpstreamException(HttpStatus status, String message) {
        super(message);
        this.status = status;
    }

    public HttpStatus getStatus() {
        return status;
    }

    public static UpstreamException notFound(String what, Long id) {
        return new UpstreamException(HttpStatus.NOT_FOUND, "No " + what + " with id " + id);
    }

    public static UpstreamException unavailable(String what) {
        return new UpstreamException(HttpStatus.SERVICE_UNAVAILABLE,
                "Cannot reach patient-service to look up the " + what + ". Try again shortly.");
    }
}
