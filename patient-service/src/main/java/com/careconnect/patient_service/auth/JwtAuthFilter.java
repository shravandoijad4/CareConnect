package com.careconnect.patient_service.auth;

import java.io.IOException;
import java.util.List;

import org.slf4j.MDC;
import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import com.careconnect.patient_service.logging.RequestContext;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;

/**
 * Runs on every request. If it carries "Authorization: Bearer <token>" with a valid token
 * for an enabled user, marks the request as logged in as that user.
 *
 * It never rejects a request itself: with no (or a bad) token it simply leaves the request
 * anonymous, and SecurityConfig's rules then decide whether that is allowed.
 * Not a @Component on purpose - SecurityConfig adds it to the security filter chain.
 */
@RequiredArgsConstructor
public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final JwtService jwtService;
    private final UserRepository userRepository;

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER)) {
            jwtService.parse(header.substring(BEARER.length()).trim()).ifPresent(this::authenticate);
        }
        chain.doFilter(request, response);
    }

    private void authenticate(Claims claims) {
        String email = claims.getSubject();
        Long clinicId = clinicId(claims);
        // A token with no clinic predates multi-tenancy. Leaving the request anonymous makes it
        // a 401 instead of a guess at which clinic's data it may see.
        if (email == null || email.isBlank() || clinicId == null) {
            return;
        }
        userRepository.findByEmail(email)
                .filter(User::isEnabled) // a disabled account stops working immediately, even with a valid token
                .filter(user -> user.getClinic().isEnabled())
                .ifPresent(user -> {
                    var auth = new UsernamePasswordAuthenticationToken(
                            user.getEmail(), null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                    auth.setDetails(clinicId);
                    SecurityContextHolder.getContext().setAuthentication(auth);
                    // Identify the verified user in the logs by DATABASE ID, not email:
                    // log lines are copied around (files, cloud log viewers, support tickets)
                    // and must never carry personal data. The id joins straight back to the
                    // users table when you really need to know who it was.
                    // AuditService turns this id back into an email for the audit trail,
                    // which is meant to name the person.
                    MDC.put(RequestContext.USER_ID, String.valueOf(user.getId()));
                });
    }

    private static Long clinicId(Claims claims) {
        Object raw = claims.get(JwtService.CLINIC_ID_CLAIM);
        return raw instanceof Number number ? number.longValue() : null;
    }
}
