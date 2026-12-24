package com.careconnet.appointment_service.config;

import org.springframework.context.annotation.Configuration;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.info.Info;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import io.swagger.v3.oas.annotations.servers.Server;

@Configuration
@OpenAPIDefinition(
        info = @Info(title = "CareConnect Appointment Service API", version = "v1",
                description = "Appointments between a patient and a doctor. "
                        + "Tokens are issued by patient-service and verified here with the shared secret."),
        security = @SecurityRequirement(name = OpenApiConfig.BEARER_AUTH),
        servers = {
                @Server(url = "${app.openapi.gateway-url:http://localhost:8080}", description = "API gateway"),
                @Server(url = "${app.openapi.direct-url:http://localhost:8082}", description = "Direct")
        })
@SecurityScheme(
        name = OpenApiConfig.BEARER_AUTH,
        type = SecuritySchemeType.HTTP,
        scheme = "bearer",
        bearerFormat = "JWT",
        description = "Log in with POST /api/auth/login on patient-service, "
                + "then paste the returned token here (without the word Bearer).")
public class OpenApiConfig {

    static final String BEARER_AUTH = "bearerAuth";
}
