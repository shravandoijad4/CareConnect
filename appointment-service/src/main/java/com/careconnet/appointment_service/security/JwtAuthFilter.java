package com.careconnet.appointment_service.security;

import java.io.IOException;
import java.util.List;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

import io.jsonwebtoken.Claims;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class JwtAuthFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final JwtService jwtService;

    public JwtAuthFilter(JwtService jwtService) {
        this.jwtService = jwtService;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith(BEARER)) {
            jwtService.parse(header.substring(BEARER.length()).trim())
                    .ifPresent(JwtAuthFilter::authenticate);
        }
        chain.doFilter(request, response);
    }

    private static void authenticate(Claims claims) {
        String email = claims.getSubject();
        String role = claims.get("role", String.class);
        if (email == null || email.isBlank() || role == null || role.isBlank()) {
            return;
        }
        var auth = new UsernamePasswordAuthenticationToken(
                email, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        auth.setDetails(doctorId(claims));
        SecurityContextHolder.getContext().setAuthentication(auth);
    }

    private static Long doctorId(Claims claims) {
        Object raw = claims.get("doctorId");
        return raw instanceof Number number ? number.longValue() : null;
    }
}
