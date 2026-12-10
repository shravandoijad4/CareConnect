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
            jwtService.parse(header.substring(BEARER.length()).trim())
                    .map(Claims::getSubject)
                    .flatMap(userRepository::findByEmail)
                    .filter(User::isEnabled) // a disabled account stops working immediately, even with a valid token
                    .ifPresent(user -> {
                        var auth = new UsernamePasswordAuthenticationToken(
                                user.getEmail(), null,
                                List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())));
                        SecurityContextHolder.getContext().setAuthentication(auth);
                        // Logs and the audit trail now show the verified user.
                        MDC.put(RequestContext.USER_ID, user.getEmail());
                    });
        }
        chain.doFilter(request, response);
    }
}
