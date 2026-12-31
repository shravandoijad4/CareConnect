package com.careconnect.patient_service.config;

import java.io.IOException;
import java.time.LocalDateTime;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import com.careconnect.patient_service.auth.JwtAuthFilter;
import com.careconnect.patient_service.auth.JwtService;
import com.careconnect.patient_service.auth.UserRepository;
import com.careconnect.patient_service.exception.ApiError;
import com.careconnect.patient_service.logging.RequestContext;

import jakarta.servlet.http.HttpServletResponse;
import tools.jackson.databind.json.JsonMapper;

/**
 * Who may call what. Every request passes through this filter chain before reaching a controller.
 *
 * Conditional on there being a servlet web application at all: an onboarding run
 * (--spring.profiles.active=provision) starts no HTTP server, so HttpSecurity does not exist and
 * there is nothing to secure. The condition is on the web type, not on a profile name, so no
 * profile anyone invents can switch the HTTP rules off while HTTP is still being served.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class SecurityConfig {

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http,
                                            JwtService jwtService,
                                            UserRepository userRepository,
                                            JsonMapper jsonMapper) throws Exception {
        http
                // CSRF protects cookie-based sessions. We use a bearer token in a header, not cookies, so it doesn't apply.
                .csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults()) // uses CorsConfig
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(HttpMethod.OPTIONS, "/**").permitAll() // browser CORS preflight
                        .requestMatchers("/api/auth/login").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/clinics/register").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/info").permitAll()
                        // API docs (springdoc): the page and JSON only describe endpoints, they hold no patient data.
                        // The "prod" profile turns springdoc off (application-prod.yml), so in production
                        // these paths do not exist at all and this rule simply never matches anything.
                        .requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/patients/*/claim").hasRole("DOCTOR")
                        .requestMatchers(HttpMethod.DELETE, "/api/patients/**").hasRole("ADMIN")
                        .requestMatchers("/api/audit-logs/**").hasRole("ADMIN")
                        .requestMatchers("/api/users/**").hasRole("ADMIN")
                        // doctors: any logged-in staff may read (and /me), only ADMIN may change
                        .requestMatchers(HttpMethod.GET, "/api/doctors/**").authenticated()
                        .requestMatchers("/api/doctors/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((req, res, ex) ->
                                writeError(res, jsonMapper, HttpStatus.UNAUTHORIZED, "Authentication required"))
                        .accessDeniedHandler((req, res, ex) ->
                                writeError(res, jsonMapper, HttpStatus.FORBIDDEN, "You do not have permission to do this")))
                .addFilterBefore(new JwtAuthFilter(jwtService, userRepository),
                        UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }

    /** Same JSON shape as every other error (see ApiError), so the frontend handles all errors one way. */
    private static void writeError(HttpServletResponse res, JsonMapper mapper, HttpStatus status, String message)
            throws IOException {
        res.setStatus(status.value());
        res.setContentType(MediaType.APPLICATION_JSON_VALUE);
        mapper.writeValue(res.getOutputStream(),
                new ApiError(status.value(), status.getReasonPhrase(), message, null,
                        RequestContext.requestId(), LocalDateTime.now()));
    }
}
