package com.careconnect.patient_service.provisioning;

import java.util.regex.Pattern;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Slf4j
@RestController
@RequestMapping("/api/clinics")
@RequiredArgsConstructor
public class ClinicRegistrationController {

    private static final String FORWARDED_FOR = "X-Forwarded-For";
    private static final Pattern IP_LIKE = Pattern.compile("[0-9a-fA-F.:]{3,45}");

    private final ClinicProvisioningService provisioningService;
    private final RegistrationRateLimiter rateLimiter;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ClinicRegistrationResponse register(@Valid @RequestBody ClinicRegistrationRequest request,
                                               HttpServletRequest httpRequest) {
        rateLimiter.check(caller(httpRequest));
        ProvisionedClinic created = provisioningService.provision(
                request.toNewClinic(), ClinicProvisioningSource.SELF_REGISTRATION);

        log.info("Clinic id={} slug={} registered and is awaiting approval", created.clinicId(), created.slug());
        return ClinicRegistrationResponse.pendingApproval();
    }

    private static String caller(HttpServletRequest request) {
        String forwarded = request.getHeader(FORWARDED_FOR);
        if (forwarded != null) {
            String first = forwarded.split(",", 2)[0].trim();
            if (IP_LIKE.matcher(first).matches()) {
                return first;
            }
        }
        return request.getRemoteAddr();
    }
}
