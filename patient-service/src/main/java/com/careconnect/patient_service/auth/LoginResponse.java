package com.careconnect.patient_service.auth;

/** What the frontend gets after a successful login. The token goes in the Authorization header of later requests. */
public record LoginResponse(
        String token,
        String tokenType,
        long expiresInSeconds,
        String email,
        String fullName,
        Role role
) {}
