package com.careconnect.patient_service.auth;

import java.time.LocalDateTime;

/** What the API returns about a user. Deliberately has no passwordHash. */
public record UserResponse(
        Long id,
        String email,
        String fullName,
        Role role,
        boolean enabled,
        LocalDateTime createdAt
) {

    public static UserResponse from(User user) {
        return new UserResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRole(),
                user.isEnabled(),
                user.getCreatedAt());
    }
}
