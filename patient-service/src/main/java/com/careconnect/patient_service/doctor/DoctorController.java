package com.careconnect.patient_service.doctor;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

/**
 * Doctor profiles. Reads: any logged-in staff. Writes: ADMIN only (enforced in SecurityConfig).
 * /me is for the logged-in doctor to see their own profile.
 */
@RestController
@RequestMapping("/api/doctors")
@RequiredArgsConstructor
public class DoctorController {

    private final DoctorService doctorService;

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public DoctorResponse create(@Valid @RequestBody CreateDoctorRequest request) {
        return doctorService.create(request);
    }

    @GetMapping
    public List<DoctorResponse> list() {
        return doctorService.list();
    }

    @GetMapping("/me")
    public DoctorResponse me(Authentication authentication) {
        return doctorService.getByEmail(authentication.getName()); // JwtAuthFilter sets the email as the name
    }

    @GetMapping("/{id}")
    public DoctorResponse get(@PathVariable Long id) {
        return doctorService.get(id);
    }

    @PutMapping("/{id}")
    public DoctorResponse update(@PathVariable Long id, @Valid @RequestBody UpdateDoctorRequest request) {
        return doctorService.update(id, request);
    }

    @PatchMapping("/{id}/enabled")
    public DoctorResponse setEnabled(@PathVariable Long id, @RequestParam boolean value) {
        return doctorService.setEnabled(id, value);
    }
}
