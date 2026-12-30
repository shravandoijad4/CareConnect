package com.careconnect.patient_service.auth;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Date;
import java.util.Optional;

import javax.crypto.SecretKey;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.JwtBuilder;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

/**
 * Creates and checks login tokens (JWTs).
 * A token is signed with a secret only the server knows, so nobody can forge or edit one
 * without the signature check failing.
 */
@Service
public class JwtService {

    public static final String CLINIC_ID_CLAIM = "clinic_id";

    private final SecretKey key;
    private final Duration expiration;

    public JwtService(
            @Value("${app.jwt.secret}") String secret,
            @Value("${app.jwt.expiration-minutes}") long expirationMinutes) {
        byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
        if (bytes.length < 32) {
            // HS256 needs a 256-bit key; fail at startup rather than run with a weak one.
            throw new IllegalStateException("JWT_SECRET must be at least 32 characters");
        }
        this.key = Keys.hmacShaKeyFor(bytes);
        this.expiration = Duration.ofMinutes(expirationMinutes);
    }

    /**
     * Builds a signed token holding who the user is (email), which clinic they belong to,
     * what they may do (role) and, for a doctor, which profile they are.
     */
    public String generateToken(User user, Long doctorId) {
        if (user.getClinic() == null) {
            throw new IllegalStateException("User id=" + user.getId() + " has no clinic: refusing to issue a token");
        }
        Date now = new Date();
        JwtBuilder builder = Jwts.builder()
                .subject(user.getEmail())
                .claim("role", user.getRole().name())
                .claim(CLINIC_ID_CLAIM, user.getClinic().getId());
        if (doctorId != null) {
            builder.claim("doctorId", doctorId);
        }
        return builder
                .issuedAt(now)
                .expiration(new Date(now.getTime() + expiration.toMillis()))
                .signWith(key)
                .compact();
    }

    /** Returns the token's contents if the signature is valid and it has not expired, otherwise empty. */
    public Optional<Claims> parse(String token) {
        try {
            return Optional.of(Jwts.parser().verifyWith(key).build().parseSignedClaims(token).getPayload());
        } catch (JwtException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    public long expiresInSeconds() {
        return expiration.toSeconds();
    }
}
