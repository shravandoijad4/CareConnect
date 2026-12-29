package com.careconnect.patient_service.controller;

import org.springframework.http.HttpStatus;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import com.careconnect.patient_service.dto.PageResponse;
import com.careconnect.patient_service.dto.PatientRequest;
import com.careconnect.patient_service.dto.PatientResponse;
import com.careconnect.patient_service.dto.PatientStatsResponse;
import com.careconnect.patient_service.service.PatientService;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;

@Tag(name = "Patients", description = "Create, view, update, claim and delete patients. "
        + "A DOCTOR works with their own patients (and can claim unassigned ones); an ADMIN sees everyone.")
@RestController
@RequestMapping("/api/patients")
@RequiredArgsConstructor
public class PatientController {

    private final PatientService patientService;

    @Operation(summary = "Add a patient",
            description = "A DOCTOR's patient is assigned to that doctor automatically. "
                    + "An ADMIN may send doctorId to choose the doctor, or leave it out for an unassigned patient.")
    @ApiResponse(responseCode = "201", description = "Patient created")
    @ApiResponse(responseCode = "400", description = "Validation failed (for example a missing name or a bad email)")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "409", description = "A patient with this email already exists")
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public PatientResponse create(@Valid @RequestBody PatientRequest request, Authentication auth) {
        return patientService.create(request, auth.getName(), isAdmin(auth));
    }

    @Operation(summary = "List patients, one page at a time",
            description = "ADMIN: every patient. DOCTOR: their own patients plus unassigned ones. "
                    + "Paging, searching, filtering and sorting all happen in the database, so the response "
                    + "size does not grow with the patients table. The body is a PageResponse envelope "
                    + "({content, page, size, totalElements, totalPages, first, last}), never a bare array. "
                    + "totalElements counts only the patients this user may see.")
    @ApiResponse(responseCode = "200", description = "One page of visible patients (content may be empty)")
    @ApiResponse(responseCode = "400", description = "A query parameter is not a number")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @GetMapping
    public PageResponse<PatientResponse> getAll(
            @Parameter(description = "Page number, starting at 0. Negative values are treated as 0.", example = "0")
            @RequestParam(defaultValue = "0") int page,
            @Parameter(description = "Rows per page. Clamped to at least 1 and at most 100.", example = "20")
            @RequestParam(defaultValue = "20") int size,
            @Parameter(description = "property,direction. Sortable: id, firstName, lastName, email, phone, "
                    + "dateOfBirth, gender, bloodGroup, createdAt, updatedAt. An unknown property falls back to "
                    + "lastName. id,asc is always appended so pages never repeat or skip a row.",
                    example = "lastName,asc")
            @RequestParam(defaultValue = "lastName,asc") String sort,
            @Parameter(description = "Case-insensitive text matched against first name, last name, email, phone, "
                    + "the doctor's name and the doctor's department. Blank or absent means no filtering.",
                    example = "sharma")
            @RequestParam(required = false) String search,
            @Parameter(description = "all, assigned, unassigned or mine. An unknown value is treated as all. "
                    + "mine is always empty for an ADMIN, who has no doctor profile.", example = "all")
            @RequestParam(defaultValue = "all") String filter,
            Authentication auth) {
        return patientService.getAll(auth.getName(), isAdmin(auth), search, filter, page, size, sort);
    }

    @Operation(summary = "Patient counts for the stat cards",
            description = "One aggregate query over the patients this user may see, ignoring search and filter. "
                    + "ADMIN: total is every patient and mine is always 0. DOCTOR: total is own plus unassigned, "
                    + "assigned and mine are the doctor's own patients.")
    @ApiResponse(responseCode = "200", description = "The four counts")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @GetMapping("/stats")
    public PatientStatsResponse stats(Authentication auth) {
        return patientService.stats(auth.getName(), isAdmin(auth));
    }

    @Operation(summary = "Get one patient",
            description = "Viewing a patient is recorded in the audit log. "
                    + "A patient that belongs to another doctor is reported as not found.")
    @ApiResponse(responseCode = "200", description = "The patient")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "404", description = "No such patient, or not visible to this user")
    @GetMapping("/{id}")
    public PatientResponse getById(
            @Parameter(description = "Patient id", example = "1") @PathVariable Long id,
            Authentication auth) {
        return patientService.getById(id, auth.getName(), isAdmin(auth));
    }

    @Operation(summary = "Update a patient",
            description = "A DOCTOR can update only their own patients and cannot change the doctor. "
                    + "An ADMIN must send the current doctorId, otherwise the patient becomes unassigned.")
    @ApiResponse(responseCode = "200", description = "Patient updated")
    @ApiResponse(responseCode = "400", description = "Validation failed")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "404", description = "No such patient, or not visible to this user")
    @PutMapping("/{id}")
    public PatientResponse update(
            @Parameter(description = "Patient id", example = "1") @PathVariable Long id,
            @Valid @RequestBody PatientRequest request,
            Authentication auth) {
        return patientService.update(id, request, auth.getName(), isAdmin(auth));
    }

    /** DOCTOR only (SecurityConfig). The doctor is taken from the login, never from the request. */
    @Operation(summary = "Claim an unassigned patient",
            description = "DOCTOR only. Assigns the patient to the logged-in doctor. "
                    + "Only one doctor can win if several claim at the same time.")
    @ApiResponse(responseCode = "200", description = "Patient is now assigned to you")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "403", description = "Only a DOCTOR can claim patients")
    @ApiResponse(responseCode = "409", description = "Already assigned to a doctor")
    @PostMapping("/{id}/claim")
    public PatientResponse claim(
            @Parameter(description = "Patient id", example = "1") @PathVariable Long id,
            Authentication auth) {
        return patientService.claim(id, auth.getName());
    }

    @Operation(summary = "Delete a patient", description = "ADMIN only. A copy of the record is kept in the audit log.")
    @ApiResponse(responseCode = "204", description = "Patient deleted")
    @ApiResponse(responseCode = "401", description = "Missing or invalid token")
    @ApiResponse(responseCode = "403", description = "Only an ADMIN can delete patients")
    @ApiResponse(responseCode = "404", description = "No such patient")
    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(@Parameter(description = "Patient id", example = "1") @PathVariable Long id) {
        patientService.delete(id);
    }

    /** JwtAuthFilter gives every user exactly one authority: ROLE_<role>. */
    private static boolean isAdmin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> a.getAuthority().equals("ROLE_ADMIN"));
    }
}
