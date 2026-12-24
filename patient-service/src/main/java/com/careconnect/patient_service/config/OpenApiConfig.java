package com.careconnect.patient_service.config;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;

/**
 * Settings for the generated API docs (springdoc / OpenAPI).
 *
 * This only DESCRIBES how our API is secured so Swagger UI can show an "Authorize" button.
 * The real checks still happen in SecurityConfig and JwtAuthFilter - nothing here protects an endpoint.
 */
@Configuration
@OpenAPIDefinition(
        info = @Info(title = "CareConnect Patient Service API", version = "v1",
                description = "Patients, doctors and authentication for the CareConnect clinic system."),
        // Every endpoint is documented as needing the "bearerAuth" scheme defined below.
        security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
        servers = {
                @Server(url = "${app.openapi.gateway-url:http://localhost:8080}", description = "API gateway"),
                @Server(url = "${app.openapi.direct-url:http://localhost:8081}", description = "Direct")
        })
@SecurityScheme(
        name = OpenApiConfig.BEARER_AUTH,
        type = SecuritySchemeType.HTTP,   // plain HTTP authentication ...
        scheme = "bearer",                // ... of the "Authorization: Bearer <token>" kind
        bearerFormat = "JWT",             // only a hint shown in the UI
        description = "Log in with POST /api/auth/login, then paste the returned token here (without the word Bearer).")
public class OpenApiConfig {

    static final String BEARER_AUTH = "bearerAuth";
}
